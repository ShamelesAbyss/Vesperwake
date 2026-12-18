// SPDX-License-Identifier: Apache-2.0
#define VK_USE_PLATFORM_ANDROID_KHR 1
#include <android/hardware_buffer_jni.h>
#include <android/log.h>
#include <jni.h>
#include "eidolith_ahb_admission.hpp"
#include "eidolith_ahb_device_support.hpp"
#include "eidolith_ahb_witness.hpp"
#include <array>
#include <atomic>
#include <cstdint>
#include <limits>
#include <memory>
#include <type_traits>

#if !defined(VESPER_EIDOLITH_FIELD_TERRAIN) || !VESPER_EIDOLITH_FIELD_TERRAIN
#error "Include this translation unit only in the isolated Strata Field terrain APK."
#endif
#if defined(VESPER_EIDOLITH_AHB_WITNESS) && VESPER_EIDOLITH_AHB_WITNESS
#error "Field mode and its isolated WSI witness may not create parallel Vulkan runtimes."
#endif

namespace {
using namespace eidolith;
// These numbers are the JNI ABI; the independently built Kotlin endpoint
// keeps one scope until nativeClose returns closed or explicitly quarantined.
enum Status : jint {
    Pending = 0, Ready = 1, Closed = 2,
    Unsupported = -1, Invalid = -2, WrongOwner = -3, DeviceLost = -4, DriverError = -5, Quarantined = -6, OpenBusy = -7
};

// Isolated Field build only. Fixed vocabulary and saturating count; never
// record coordinates, tokens, handles, identity, driver strings or user data.
std::atomic<unsigned> fieldDiagnosticCount{};
void fieldDiagnostic(const char* phase, Status status, const char* reason, const char* atlas = "none") noexcept {
    auto before = fieldDiagnosticCount.load(std::memory_order_relaxed);
    while (before < 12 && !fieldDiagnosticCount.compare_exchange_weak(
               before, before + 1, std::memory_order_relaxed)) {}
    if (before >= 12) return;
    (void)__android_log_print(ANDROID_LOG_INFO, "VesperEidField",
        "EIDOLITH_FIELD_NATIVE: phase=%s status=%d reason=%s atlas=%s",
        phase, static_cast<int>(status), reason, atlas);
}

#if defined(VESPER_EIDOLITH_FIELD_EXPORT) && VESPER_EIDOLITH_FIELD_EXPORT
enum class ExportPhase : unsigned { candidate = 1, queued = 2, fenced = 4 };
void routeDiagnostic(ExportPhase phase, const char* detail) noexcept {
    static std::atomic<unsigned> seen{};
    const auto bit=static_cast<unsigned>(phase);
    if (!(seen.fetch_or(bit,std::memory_order_relaxed)&bit))
        __android_log_print(ANDROID_LOG_INFO,"EidolithFieldNative",
                            "EIDOLITH_FIELD_NATIVE_ROUTE: vulkan_owned_ahb_export %s",detail);
}
#endif

Status workerJavaContext(JNIEnv* env) noexcept {
    // Guard only open: subsequent entrypoints also require a thread-local
    // context and exact token, so caller cannot submit or close from UI.
    auto api = env->FindClass("android/os/Build$VERSION");
    if (!api || env->ExceptionCheck()) return DriverError;
    auto apiField = env->GetStaticFieldID(api, "SDK_INT", "I");
    if (!apiField || env->ExceptionCheck()) return DriverError;
    const auto level = env->GetStaticIntField(api, apiField);
    if (env->ExceptionCheck()) return DriverError;
    if (level < 29) return Unsupported;
    auto looper = env->FindClass("android/os/Looper");
    if (!looper || env->ExceptionCheck()) return DriverError;
    const auto mainMethod = env->GetStaticMethodID(looper, "getMainLooper", "()Landroid/os/Looper;");
    if (!mainMethod || env->ExceptionCheck()) return DriverError;
    const auto currentMethod = env->GetStaticMethodID(looper, "myLooper", "()Landroid/os/Looper;");
    if (!currentMethod || env->ExceptionCheck()) return DriverError;
    const auto main = env->CallStaticObjectMethod(looper, mainMethod);
    if (!main || env->ExceptionCheck()) return DriverError;
    const auto current = env->CallStaticObjectMethod(looper, currentMethod);
    if (env->ExceptionCheck()) return DriverError;
    return current && env->IsSameObject(main, current) ? Invalid : Ready;
}

Status fromVk(VkResult result) noexcept {
    if (result == VK_SUCCESS) return Ready;
    return result == VK_ERROR_DEVICE_LOST ? DeviceLost : DriverError;
}

Status inspectOutputFormat(PFN_vkGetPhysicalDeviceImageFormatProperties2 getFormat,
                           VkPhysicalDevice physical) noexcept {
#if defined(VESPER_EIDOLITH_FIELD_EXPORT) && VESPER_EIDOLITH_FIELD_EXPORT
    const auto result=ahb::field_export::inspect(getFormat,physical);
    return result==VK_ERROR_FORMAT_NOT_SUPPORTED ? Unsupported : fromVk(result);
#else
    VkPhysicalDeviceExternalImageFormatInfo handle{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_EXTERNAL_IMAGE_FORMAT_INFO};
    handle.handleType = VK_EXTERNAL_MEMORY_HANDLE_TYPE_ANDROID_HARDWARE_BUFFER_BIT_ANDROID;
    VkPhysicalDeviceImageFormatInfo2 input{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_IMAGE_FORMAT_INFO_2};
    input.pNext = &handle;
    input.format = VK_FORMAT_R8G8B8A8_UNORM;
    input.type = VK_IMAGE_TYPE_2D;
    input.tiling = VK_IMAGE_TILING_OPTIMAL;
    input.usage = VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
    VkExternalImageFormatProperties external{VK_STRUCTURE_TYPE_EXTERNAL_IMAGE_FORMAT_PROPERTIES};
    VkImageFormatProperties2 output{VK_STRUCTURE_TYPE_IMAGE_FORMAT_PROPERTIES_2};
    output.pNext = &external;
    const auto result = getFormat(physical, &input, &output);
    if (result == VK_ERROR_FORMAT_NOT_SUPPORTED) return Unsupported;
    if (result != VK_SUCCESS) return fromVk(result);
    const auto& format = output.imageFormatProperties;
    const auto& memory = external.externalMemoryProperties;
    return format.maxExtent.width >= chunk_copy::chunkSide && format.maxExtent.height >= chunk_copy::chunkSide &&
           format.maxMipLevels >= 1 && format.maxArrayLayers >= 1 && (format.sampleCounts & VK_SAMPLE_COUNT_1_BIT) &&
           (memory.compatibleHandleTypes & handle.handleType) &&
           (memory.externalMemoryFeatures & VK_EXTERNAL_MEMORY_FEATURE_IMPORTABLE_BIT) ? Ready : Unsupported;
#endif
}

struct Device final {
    VkInstance instance{};
    VkPhysicalDevice physical{};
    VkDevice device{};
    VkQueue queue{};
    std::uint32_t family{VK_QUEUE_FAMILY_IGNORED};
    ~Device() {
        // Owner has already drained its exact fence and destroyed children.
        // No swapchain, VkSurface, ANativeWindow, or vkDeviceWaitIdle.
        if (device) vkDestroyDevice(device, nullptr);
        if (instance) vkDestroyInstance(instance, nullptr);
    }

    Status open() {
        using ahb::LoaderSupport;
        const auto loader = ahb::androidBufferLoader();
        if (loader != LoaderSupport::available) return loader == LoaderSupport::absent ? Unsupported : DriverError;
        VkApplicationInfo app{VK_STRUCTURE_TYPE_APPLICATION_INFO};
        app.pApplicationName = "EIDOLITH Field terrain"; app.apiVersion = VK_API_VERSION_1_1;
        VkInstanceCreateInfo create{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
        create.pApplicationInfo = &app;
        const auto started = fromVk(vkCreateInstance(&create, nullptr, &instance));
        if (started != Ready) return started;
        const auto getFormat = reinterpret_cast<PFN_vkGetPhysicalDeviceImageFormatProperties2>(
            vkGetInstanceProcAddr(instance, "vkGetPhysicalDeviceImageFormatProperties2"));
        if (!getFormat) return DriverError;
        std::array<VkPhysicalDevice, 16> devices{};
        uint32_t count = 0;
        auto status = fromVk(vkEnumeratePhysicalDevices(instance, &count, nullptr));
        if (status != Ready) return status;
        if (!count) return Unsupported;
        if (count > devices.size()) return DriverError;
        status = fromVk(vkEnumeratePhysicalDevices(instance, &count, devices.data()));
        if (status != Ready) return status;
        bool operationalFailure = false;
        for (uint32_t i = 0; i < count && !physical; ++i) {
            const auto extensions = ahb::androidBufferExtensions(devices[i]);
            if (extensions == ahb::AndroidBufferExtensions::error) operationalFailure = true;
            if (extensions != ahb::AndroidBufferExtensions::supported) continue;
            const auto format = inspectOutputFormat(getFormat, devices[i]);
            if (format == DeviceLost) return DeviceLost;
            if (format != Ready) {
                operationalFailure |= format != Unsupported;
                continue;
            }
            std::array<VkQueueFamilyProperties, 64> families{};
            uint32_t n = 0;
            vkGetPhysicalDeviceQueueFamilyProperties(devices[i], &n, nullptr);
            if (n > families.size()) { operationalFailure = true; continue; }
            vkGetPhysicalDeviceQueueFamilyProperties(devices[i], &n, families.data());
            for (uint32_t j = 0; j < n; ++j) {
                const auto grain = families[j].minImageTransferGranularity;
                if (!families[j].queueCount || !(families[j].queueFlags & VK_QUEUE_GRAPHICS_BIT) ||
                    !grain.width || !grain.height || grain.depth != 1 ||
                    chunk_copy::tile % grain.width || chunk_copy::tile % grain.height) continue;
                physical = devices[i];
                family = j;
                break;
            }
        }
        if (!physical) return operationalFailure ? DriverError : Unsupported;
        const float priority = 1.0f;
        VkDeviceQueueCreateInfo queues{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
        queues.queueFamilyIndex = family; queues.queueCount = 1; queues.pQueuePriorities = &priority;
        const char* extensions[] = { VK_ANDROID_EXTERNAL_MEMORY_ANDROID_HARDWARE_BUFFER_EXTENSION_NAME,
                                     VK_EXT_QUEUE_FAMILY_FOREIGN_EXTENSION_NAME };
        VkDeviceCreateInfo init{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO};
        init.queueCreateInfoCount = 1; init.pQueueCreateInfos = &queues;
        init.enabledExtensionCount = 2; init.ppEnabledExtensionNames = extensions;
        status = fromVk(vkCreateDevice(physical, &init, nullptr, &device));
        if (status != Ready) return status;
#if defined(VESPER_EIDOLITH_FIELD_EXPORT) && VESPER_EIDOLITH_FIELD_EXPORT
        if (!vkGetDeviceProcAddr(device,"vkGetMemoryAndroidHardwareBufferANDROID")) return Unsupported;
#endif
        vkGetDeviceQueue(device, family, 0, &queue);
        return queue ? Ready : DriverError;
    }

    ahb::Context witnessContext() const noexcept {
        return {instance, physical, device, queue, family, true, true, true};
    }
    atlas::VulkanOwner atlasOwner() const noexcept { return {physical, device, queue, family}; }
};

struct Session final {
    // Destruction reverse order: drop any published native ref, release job,
    // then atlas after its own known fence, only then the Vulkan device.
    Device device;
    std::unique_ptr<atlas::RetainedVulkanAtlas> atlas;
    std::unique_ptr<ahb::FieldCommands> commands;
    std::unique_ptr<ahb::Witness> job;
    ahb::Buffer published;
    atlas::Epoch epoch{};
    jlong token{};
    bool closing{}, loggedQueued{};
};
ahb::Admission fieldAdmission;
thread_local Session* active{};
std::uint64_t lastToken{};  // serialized by the process-wide owner admission

Session* owned(jlong token) noexcept { return active && token > 0 && active->token == token ? active : nullptr; }

void quarantine(Session* s) noexcept {
    // At most one chain may be abandoned to process exit on a stuck fence.
    // Leave no thread-local route allowing further work even on that thread.
    active = nullptr;
    if (!s->job || s->job->safeToClose()) delete s;
    (void)fieldAdmission.retire(true, false);
}

jint close(Session* s) noexcept {
    s->closing = true;
    if (s->job && !s->job->safeToClose()) return Pending;
    if (s->job && s->job->observedDeviceLoss()) {
        quarantine(s);
        return DeviceLost;
    }
    s->published.reset();
    s->job.reset();
    if (!s->atlas->retire()) {
        quarantine(s);
        return Quarantined;
    }
    active = nullptr;
    delete s;
    return fieldAdmission.retire(true, true) ? Closed : Quarantined;
}
} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithFieldNativeTerrain_nativeOpen(
        JNIEnv* env,jclass,jlong artEpoch,jlong surfaceEpoch) {
    if (artEpoch <= 0 || surfaceEpoch <= 0) return Invalid;
    const auto workerCheck = workerJavaContext(env);
    if (workerCheck != Ready) { fieldDiagnostic("open", workerCheck, "worker_context"); return workerCheck; }
    switch (fieldAdmission.tryClaim()) {
        case ahb::Admission::Claim::busy: return OpenBusy;
        case ahb::Admission::Claim::quarantined: return Quarantined;
        case ahb::Admission::Claim::granted: break;
    }
    bool claimed = false;
    struct Reset {
        bool& hold;
        ~Reset() { if (!hold) (void)fieldAdmission.retire(true, true); }
    } reset{claimed};
    try {
        if (lastToken == static_cast<std::uint64_t>(std::numeric_limits<jlong>::max())) {
            claimed = true;
            (void)fieldAdmission.retire(true, false);
            return Quarantined;
        }
        auto next = std::make_unique<Session>();
        const auto status = next->device.open();
        if (status == DeviceLost) {
            claimed = true;
            (void)fieldAdmission.retire(true, false);
        }
        if (status != Ready) { fieldDiagnostic("open", status, "device_open"); return status; }
        next->epoch = {static_cast<std::uint64_t>(artEpoch), static_cast<std::uint64_t>(surfaceEpoch)};
        next->atlas = std::make_unique<atlas::RetainedVulkanAtlas>(next->device.atlasOwner(), next->epoch);
        next->commands = std::make_unique<ahb::FieldCommands>(next->device.device, next->device.family);
        next->token = static_cast<jlong>(++lastToken);
        active = next.release();
        claimed = true;
        fieldDiagnostic("open", Ready, "device_ready");
#if defined(VESPER_EIDOLITH_FIELD_EXPORT) && VESPER_EIDOLITH_FIELD_EXPORT
        routeDiagnostic(ExportPhase::candidate,"candidate_ready");
#endif
        return active->token;
    } catch (...) { fieldDiagnostic("open", DriverError, "exception"); return DriverError; }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithFieldNativeTerrain_nativeSubmit(
        JNIEnv* env,jclass,jlong token,jobject bank,jintArray descriptors) {
    auto* s = owned(token);
    if (!s) return WrongOwner;
    if (s->closing) return WrongOwner;
    if (s->job) return Pending;
    using namespace chunk_copy;
    if (!descriptors || env->GetArrayLength(descriptors) != static_cast<jsize>(slotCount)) return Invalid;
    const std::uint8_t* bytes{};
    if (bank) {
        if (env->GetDirectBufferCapacity(bank) != static_cast<jlong>(atlasBytes)) return Invalid;
        bytes = static_cast<const std::uint8_t*>(env->GetDirectBufferAddress(bank));
        if (!bytes || env->ExceptionCheck()) return Invalid;
    }
    // GetIntArrayRegion snapshots Java input into this worker's private
    // descriptor array; Witness validates before any Vulkan commands/resources.
    static_assert(std::is_same_v<jint, std::int32_t>, "Field descriptors require exact jint identity");
    std::array<std::int32_t, slotCount> ids{};
    env->GetIntArrayRegion(descriptors, 0, static_cast<jsize>(slotCount), ids.data());
    if (env->ExceptionCheck()) return Invalid;
    try {
        auto job = std::make_unique<ahb::Witness>(s->device.witnessContext(), s->commands.get());
        const auto outcome = job->startTerrainRetained(*s->atlas, s->epoch, bytes, bytes ? atlasBytes : 0,
                                                       ids.data(), ids.size());
        switch (outcome) {
            case ahb::Result::pending:
                s->job = std::move(job);
                if (!s->loggedQueued) {
                    s->loggedQueued = true;
                    fieldDiagnostic("submit", Ready, "first_queued");
#if defined(VESPER_EIDOLITH_FIELD_EXPORT) && VESPER_EIDOLITH_FIELD_EXPORT
                    routeDiagnostic(ExportPhase::queued,"first_queued");
#endif
                }
                return Ready;
            case ahb::Result::unsupported:
                fieldDiagnostic("submit", Unsupported, job->diagnosticReason(), s->atlas->diagnosticReason());
                return Unsupported;
            case ahb::Result::invalidInput:
            case ahb::Result::atlasLeaseRefused:
                fieldDiagnostic("submit", Invalid, "witness_rejected", s->atlas->diagnosticReason());
                return Invalid;
            case ahb::Result::deviceLost:
                fieldDiagnostic("submit", DeviceLost, "device_lost", s->atlas->diagnosticReason());
                job.reset();  // child must be freed before the device owner
                quarantine(s);
                return DeviceLost;
            default:
                fieldDiagnostic("submit", DriverError, "witness_failed", s->atlas->diagnosticReason());
                return DriverError;
        }
    } catch (...) { fieldDiagnostic("submit", DriverError, "exception"); return DriverError; }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithFieldNativeTerrain_nativePoll(JNIEnv*,jclass,jlong token) {
    auto* s = owned(token);
    if (!s) return WrongOwner;
    if (s->closing) return close(s);
    if (!s->job) return Pending;
    if (s->published) return Ready;
    const auto outcome = s->job->tryPublish(s->published);
    if (outcome == ahb::Result::ready) {
#if defined(VESPER_EIDOLITH_FIELD_EXPORT) && VESPER_EIDOLITH_FIELD_EXPORT
        routeDiagnostic(ExportPhase::fenced,"first_fence_completed");
#endif
        return Ready;
    }
    if (outcome == ahb::Result::pending) return Pending;
    if (outcome == ahb::Result::deviceLost) {
        fieldDiagnostic("poll", DeviceLost, "device_lost");
        quarantine(s);
        return DeviceLost;
    }
    fieldDiagnostic("poll", DriverError, s->job->diagnosticReason());
    // Unknown fence failure is not safe to destroy. Close with a bounded
    // worker drain; Java watchdog may quarantine a permanently stuck chain.
    s->closing = true;
    return DriverError;
}

extern "C" JNIEXPORT jobject JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithFieldNativeTerrain_nativeTake(JNIEnv* env,jclass,jlong token) {
    auto* s = owned(token);
    if (!s || !s->job || s->closing || !s->published) return nullptr;
    auto java = AHardwareBuffer_toHardwareBuffer(env, s->published.get());
    if (!java || env->ExceptionCheck()) return nullptr;
    // Exactly one independent Java ref. Ending a scope or requesting the next
    // chunk cannot mutate or invalidate a previously imported Android bitmap.
    s->published.reset();
    s->job.reset();
    return java;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithFieldNativeTerrain_nativeClose(JNIEnv*,jclass,jlong token) {
    auto* s = owned(token);
    return s ? close(s) : WrongOwner;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithFieldNativeTerrain_nativeQuarantine(JNIEnv*,jclass,jlong token) {
    auto* s = owned(token);
    if (!s) return WrongOwner;
    quarantine(s);
    return Quarantined;
}

#if defined(VESPER_EIDOLITH_FIELD_EXPORT_TRACE)
// Not part of the game ABI; invoked only by the hosted instrumentation test.
extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithFieldNativeTerrain_nativeTimedSubmit(
        JNIEnv* env, jclass, jlong token, jobject bank, jintArray descriptors, jlongArray durations) {
    namespace timer = eidolith::field_submit_timing;
    constexpr auto count = timer::count;
    if (!durations || env->GetArrayLength(durations) != count || timer::active) return Invalid;
    timer::Tape tape{};
    timer::active = &tape;
    const auto result = Java_com_shamelessabyss_vesperwake_eidolith_EidolithFieldNativeTerrain_nativeSubmit(
        env, nullptr, token, bank, descriptors);
    timer::active = nullptr;
    if (result == Ready && tape.valid && tape.seen == (1u << count) - 1) {
        std::array<jlong, count> out{};
        for (unsigned i = 0; i < count; ++i) out[i] = tape.samples[i];
        env->SetLongArrayRegion(durations, 0, count, out.data());
    }
    return result;
}
#endif
