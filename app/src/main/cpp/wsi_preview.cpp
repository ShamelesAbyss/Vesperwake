#define VK_USE_PLATFORM_ANDROID_KHR 1
#include <android/native_window_jni.h>
#include <vulkan/vulkan.h>
#include <jni.h>
#include <algorithm>
#include <array>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include "wsi_atlas.hpp"
#include "eidolith_frame_strata.hpp"
#include <initializer_list>
#include <memory>
#include <stdexcept>

#if defined(VESPER_EIDOLITH_AHB_WITNESS) && VESPER_EIDOLITH_AHB_WITNESS
#include <android/hardware_buffer_jni.h>
#include "eidolith_ahb_admission.hpp"
#include "eidolith_ahb_witness.hpp"
#endif

#if defined(VESPER_EIDOLITH_WSI_IDENTITY) && VESPER_EIDOLITH_WSI_IDENTITY
#include "eidolith_wsi_identity.hpp"
#endif

namespace {
void check(VkResult status, const char* operation) {
    if (status == VK_SUCCESS) return;
    char message[128];
    std::snprintf(message, sizeof(message), "%s (VkResult %d)", operation, static_cast<int>(status));
    throw std::runtime_error(message);
}
struct Preview {
    ANativeWindow* window{};
    VkInstance instance{};
    VkSurfaceKHR surface{};
    VkDevice device{};
    VkPhysicalDevice physical{};
    VkFormat swapFormat=VK_FORMAT_UNDEFINED;
    VkSwapchainKHR swap{};
    VkCommandPool pool{};
    VkFence acquire{}, rendered{};
    VkQueue queue{};
    VkExtent2D extent{};
    std::array<VkImage, 16> images{};
    std::array<VkSemaphore, 16> handoff{};
    uint32_t imageCount{};
#if defined(VESPER_EIDOLITH_AHB_WITNESS) && VESPER_EIDOLITH_AHB_WITNESS
    uint32_t graphicsFamily{};
#endif
    VkCommandBuffer command{};
    bool hasAtlas{};
    bool acquirePending{}, submitted{};
    Atlas atlas;
#if defined(VESPER_EIDOLITH_WSI_IDENTITY) && VESPER_EIDOLITH_WSI_IDENTITY
    eidolith::strata::identity::Token timingIdentity{};
#endif
    ~Preview() {
        // Worker-only. An external WSI acquire is not covered by vkDeviceWaitIdle.
        if (device) {
            if (acquirePending) (void)vkWaitForFences(device, 1, &acquire, VK_TRUE, UINT64_MAX);
            if (submitted) (void)vkDeviceWaitIdle(device);
            atlas.release(device);
            for (auto sem : handoff) if (sem) vkDestroySemaphore(device, sem, nullptr);
            if (acquire) vkDestroyFence(device, acquire, nullptr);
            if (rendered) vkDestroyFence(device, rendered, nullptr);
            if (pool) vkDestroyCommandPool(device, pool, nullptr);
            if (swap) vkDestroySwapchainKHR(device, swap, nullptr);
            vkDestroyDevice(device, nullptr);
        }
        if (surface) vkDestroySurfaceKHR(instance, surface, nullptr);
        if (instance) vkDestroyInstance(instance, nullptr);
        if (window) ANativeWindow_release(window);
    }
};
#if defined(VESPER_EIDOLITH_WSI_IDENTITY) && VESPER_EIDOLITH_WSI_IDENTITY
void captureTimingIdentity(Preview& p,VkPhysicalDevice physical,uint32_t family,VkSurfaceFormatKHR format) noexcept {
    namespace identity = eidolith::strata::identity;
    p.timingIdentity={};
    if (!physical) return;
    VkPhysicalDeviceProperties properties{};
    vkGetPhysicalDeviceProperties(physical,&properties);
    // This lab negotiates Vulkan 1.0, not properties2 / driver-properties.
    // Retain the core vendor-encoded driverVersion, leave implementation ID zero.
    identity::Token observed{};
    if (identity::encode(identity::selected(properties,nullptr,family,format,p.extent),observed))
        p.timingIdentity=observed;
}
#endif

#if defined(VESPER_EIDOLITH_AHB_WITNESS) && VESPER_EIDOLITH_AHB_WITNESS
eidolith::ahb::Admission androidWitnessAdmission;

enum class AndroidBufferExtensions { supported, absent, error };
AndroidBufferExtensions androidBufferExtensions(VkPhysicalDevice device) {
    VkPhysicalDeviceProperties properties{};
    vkGetPhysicalDeviceProperties(device, &properties);
    if (properties.apiVersion < VK_API_VERSION_1_1) return AndroidBufferExtensions::absent;
    uint32_t count = 0;
    if (vkEnumerateDeviceExtensionProperties(device, nullptr, &count, nullptr) != VK_SUCCESS || count > 512)
        return AndroidBufferExtensions::error;
    if (!count) return AndroidBufferExtensions::absent;
    std::vector<VkExtensionProperties> available(count);
    if (vkEnumerateDeviceExtensionProperties(device, nullptr, &count, available.data()) != VK_SUCCESS)
        return AndroidBufferExtensions::error;
    bool ahb = false, foreign = false;
    for (uint32_t i = 0; i < count; ++i) {
        ahb |= std::strcmp(available[i].extensionName, VK_ANDROID_EXTERNAL_MEMORY_ANDROID_HARDWARE_BUFFER_EXTENSION_NAME) == 0;
        foreign |= std::strcmp(available[i].extensionName, VK_EXT_QUEUE_FAMILY_FOREIGN_EXTENSION_NAME) == 0;
    }
    return ahb && foreign ? AndroidBufferExtensions::supported : AndroidBufferExtensions::absent;
}
#endif

const char* initialize(Preview& p,const std::vector<uint32_t>* program, bool computeRequired=false,
                        [[maybe_unused]] bool bindTimingIdentity=false,
                        [[maybe_unused]] bool* androidBufferUnsupported=nullptr) {
#if defined(VESPER_EIDOLITH_AHB_WITNESS) && VESPER_EIDOLITH_AHB_WITNESS
    const bool requireAndroidBuffer = androidBufferUnsupported != nullptr;
    if (!androidWitnessAdmission.mayInitialize(requireAndroidBuffer))
        return "Unavailable: Android Vulkan witness active or quarantined";
    if (requireAndroidBuffer) *androidBufferUnsupported = false;
#endif
    VkApplicationInfo app{VK_STRUCTURE_TYPE_APPLICATION_INFO};
    app.pApplicationName = "Vesperwake WSI preview"; app.apiVersion = VK_API_VERSION_1_0;
#if defined(VESPER_EIDOLITH_AHB_WITNESS) && VESPER_EIDOLITH_AHB_WITNESS
    if (requireAndroidBuffer) {
        uint32_t version = VK_API_VERSION_1_0;
        const auto enumerate = reinterpret_cast<PFN_vkEnumerateInstanceVersion>(
            vkGetInstanceProcAddr(nullptr, "vkEnumerateInstanceVersion"));
        if (enumerate && enumerate(&version) != VK_SUCCESS)
            return "Unavailable: Vulkan loader version probe failed";
        if (!enumerate || version < VK_API_VERSION_1_1) {
            *androidBufferUnsupported = true;
            return "Unavailable: Android buffer qualification requires Vulkan 1.1";
        }
        app.apiVersion = VK_API_VERSION_1_1;
    }
#endif
    const char* extensions[] = { VK_KHR_SURFACE_EXTENSION_NAME, VK_KHR_ANDROID_SURFACE_EXTENSION_NAME };
    VkInstanceCreateInfo inst{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
    inst.enabledExtensionCount = 2; inst.ppEnabledExtensionNames = extensions; inst.pApplicationInfo = &app;
    check(vkCreateInstance(&inst, nullptr, &p.instance), "Vulkan instance");
    VkAndroidSurfaceCreateInfoKHR surface{VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR};
    surface.window = p.window;
    check(vkCreateAndroidSurfaceKHR(p.instance, &surface, nullptr, &p.surface), "Android surface");

    std::array<VkPhysicalDevice, 16> devices{};
    uint32_t count = static_cast<uint32_t>(devices.size());
    check(vkEnumeratePhysicalDevices(p.instance, &count, devices.data()), "Bounded device list");
    VkPhysicalDevice physical{};
    uint32_t family = 0;
#if defined(VESPER_EIDOLITH_AHB_WITNESS) && VESPER_EIDOLITH_AHB_WITNESS
    bool hadOrdinaryPresentQueue = false;
    bool hadPresentProbeError = false;
    bool hadAndroidExtensionsProbeError = false;
#endif
    for (uint32_t i = 0; i < count && !physical; ++i) {
#if defined(VESPER_EIDOLITH_AHB_WITNESS) && VESPER_EIDOLITH_AHB_WITNESS
        const auto extensions = requireAndroidBuffer ? androidBufferExtensions(devices[i])
                                                     : AndroidBufferExtensions::supported;
#endif
        std::array<VkQueueFamilyProperties, 64> queues{};
        uint32_t total = 0;
        vkGetPhysicalDeviceQueueFamilyProperties(devices[i], &total, nullptr);
        if (total > queues.size()) continue;
        vkGetPhysicalDeviceQueueFamilyProperties(devices[i], &total, queues.data());
        for (uint32_t j = 0; j < total; ++j) {
            if (!queues[j].queueCount || !(queues[j].queueFlags & VK_QUEUE_GRAPHICS_BIT) ||
                ((program || computeRequired) && !(queues[j].queueFlags & VK_QUEUE_COMPUTE_BIT))) continue;
            VkBool32 supported = VK_FALSE;
            const auto probe = vkGetPhysicalDeviceSurfaceSupportKHR(devices[i], j, p.surface, &supported);
#if defined(VESPER_EIDOLITH_AHB_WITNESS) && VESPER_EIDOLITH_AHB_WITNESS
            hadPresentProbeError |= probe != VK_SUCCESS;
            if (probe == VK_SUCCESS && supported) {
                hadOrdinaryPresentQueue = true;
                hadAndroidExtensionsProbeError |= extensions == AndroidBufferExtensions::error;
                if (extensions != AndroidBufferExtensions::supported) continue;
            }
#endif
            if (probe == VK_SUCCESS && supported) {
                physical = devices[i]; family = j; break;
            }
        }
    }
    if (!physical) {
#if defined(VESPER_EIDOLITH_AHB_WITNESS) && VESPER_EIDOLITH_AHB_WITNESS
        if (requireAndroidBuffer && hadOrdinaryPresentQueue &&
            !hadPresentProbeError && !hadAndroidExtensionsProbeError) {
            *androidBufferUnsupported = true;
            return "Unavailable: no presenting Vulkan 1.1 queue with Android buffer extensions";
        }
#endif
        return "Unavailable: no graphics/present queue";
    }
    p.physical=physical;
#if defined(VESPER_EIDOLITH_AHB_WITNESS) && VESPER_EIDOLITH_AHB_WITNESS
    p.graphicsFamily = family;
#endif
    VkSurfaceCapabilitiesKHR caps{};
    check(vkGetPhysicalDeviceSurfaceCapabilitiesKHR(physical, p.surface, &caps), "Surface capabilities");
    if (!(caps.supportedUsageFlags & VK_IMAGE_USAGE_TRANSFER_DST_BIT)) return "Unavailable: swapchain transfer destination";
    std::array<VkSurfaceFormatKHR, 64> formats{};
    count = static_cast<uint32_t>(formats.size());
    check(vkGetPhysicalDeviceSurfaceFormatsKHR(physical, p.surface, &count, formats.data()), "Bounded surface formats");
    VkSurfaceFormatKHR format{};
    for (uint32_t i = 0; i < count; ++i) {
        auto f = formats[i];
        if (f.colorSpace != VK_COLOR_SPACE_SRGB_NONLINEAR_KHR) continue;
        if (f.format == VK_FORMAT_UNDEFINED) f.format = VK_FORMAT_R8G8B8A8_UNORM;
        if (f.format == VK_FORMAT_R8G8B8A8_UNORM || f.format == VK_FORMAT_B8G8R8A8_UNORM) {
            format = f; break;
        }
    }
    if (format.format == VK_FORMAT_UNDEFINED) return "Unavailable: expected surface format";
    p.swapFormat=format.format;
    VkExtent2D& extent = p.extent;
    extent = caps.currentExtent;
    if (extent.width == UINT32_MAX) {
        const auto w = ANativeWindow_getWidth(p.window), h = ANativeWindow_getHeight(p.window);
        if (w < 1 || h < 1) return "Unavailable: empty window";
        extent.width = std::clamp(static_cast<uint32_t>(w), caps.minImageExtent.width, caps.maxImageExtent.width);
        extent.height = std::clamp(static_cast<uint32_t>(h), caps.minImageExtent.height, caps.maxImageExtent.height);
    }
    if (!extent.width || !extent.height || extent.width > 8192 || extent.height > 8192 ||
        uint64_t{extent.width} * extent.height > 16'777'216) return "Unavailable: preview extent limit";
    VkCompositeAlphaFlagBitsKHR alpha{};
    for (auto option : { VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR, VK_COMPOSITE_ALPHA_INHERIT_BIT_KHR,
                         VK_COMPOSITE_ALPHA_PRE_MULTIPLIED_BIT_KHR, VK_COMPOSITE_ALPHA_POST_MULTIPLIED_BIT_KHR }) {
        if (caps.supportedCompositeAlpha & option) { alpha = option; break; }
    }
    if (!alpha) return "Unavailable: surface compositing";
    const float priority = 1.0f;
    VkDeviceQueueCreateInfo queue{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
    queue.queueFamilyIndex = family; queue.queueCount = 1; queue.pQueuePriorities = &priority;
    const char* wsi = VK_KHR_SWAPCHAIN_EXTENSION_NAME;
    VkDeviceCreateInfo init{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO};
    init.queueCreateInfoCount = 1; init.pQueueCreateInfos = &queue; init.enabledExtensionCount = 1; init.ppEnabledExtensionNames = &wsi;
#if defined(VESPER_EIDOLITH_AHB_WITNESS) && VESPER_EIDOLITH_AHB_WITNESS
    const char* ahbExtensions[] = {wsi, VK_ANDROID_EXTERNAL_MEMORY_ANDROID_HARDWARE_BUFFER_EXTENSION_NAME,
                                  VK_EXT_QUEUE_FAMILY_FOREIGN_EXTENSION_NAME};
    if (requireAndroidBuffer) {
        init.enabledExtensionCount = 3;
        init.ppEnabledExtensionNames = ahbExtensions;
    }
    if (!androidWitnessAdmission.mayInitialize(requireAndroidBuffer))
        return "Unavailable: Vulkan lab unavailable before device creation";
#endif
    check(vkCreateDevice(physical, &init, nullptr, &p.device), "Swapchain device");
    vkGetDeviceQueue(p.device, family, 0, &p.queue);

    VkSwapchainCreateInfoKHR swap{VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR};
    swap.surface = p.surface; swap.minImageCount = std::max(caps.minImageCount, 2u);
    if (caps.maxImageCount) swap.minImageCount = std::min(swap.minImageCount, caps.maxImageCount);
    if (swap.minImageCount > 16) return "Unavailable: swapchain image limit";
    swap.imageFormat = format.format; swap.imageColorSpace = format.colorSpace; swap.imageExtent = extent;
    swap.imageArrayLayers = 1; swap.imageUsage = VK_IMAGE_USAGE_TRANSFER_DST_BIT;
    swap.imageSharingMode = VK_SHARING_MODE_EXCLUSIVE; swap.preTransform = caps.currentTransform;
    swap.compositeAlpha = alpha; swap.presentMode = VK_PRESENT_MODE_FIFO_KHR; swap.clipped = VK_TRUE;
    check(vkCreateSwapchainKHR(p.device, &swap, nullptr, &p.swap), "Swapchain creation");
    p.imageCount = static_cast<uint32_t>(p.images.size());
    check(vkGetSwapchainImagesKHR(p.device, p.swap, &p.imageCount, p.images.data()), "Bounded swapchain images");
    VkFenceCreateInfo fence{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
    check(vkCreateFence(p.device, &fence, nullptr, &p.acquire), "Acquire fence");
    check(vkCreateFence(p.device, &fence, nullptr, &p.rendered), "Completion fence");
    VkSemaphoreCreateInfo sem{VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO};
    // Rendering completion is not presentation completion. A new acquire of
    // this exact image is what makes its previous present-wait semaphore safe
    // to signal again.
    for (uint32_t i = 0; i < p.imageCount; ++i)
        check(vkCreateSemaphore(p.device, &sem, nullptr, &p.handoff[i]), "Present semaphore");
    VkCommandPoolCreateInfo pool{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
    pool.queueFamilyIndex = family;
    check(vkCreateCommandPool(p.device, &pool, nullptr, &p.pool), "Command pool");
    VkCommandBufferAllocateInfo buffer{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
    buffer.commandPool = p.pool; buffer.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY; buffer.commandBufferCount = 1;
    check(vkAllocateCommandBuffers(p.device, &buffer, &p.command), "Command buffer");
    // Prepare the atlas only after this replacement surface admits a swapchain.
    if(program && !p.atlas.setup(physical,p.device,format.format,*program,check))
        return "Unavailable: storage atlas, blit features, or coherent readback";
    p.hasAtlas = program != nullptr;
#if defined(VESPER_EIDOLITH_WSI_IDENTITY) && VESPER_EIDOLITH_WSI_IDENTITY
    if (bindTimingIdentity) captureTimingIdentity(p,physical,family,format);
#endif
    return nullptr;
}

using TimingSample = std::array<jlong, 4>;
constexpr const char* timingQueued = "Vulkan timing queued";
constexpr uint64_t acquireWaitNanos = 100'000'000;
constexpr uint64_t fenceWaitNanos = 500'000'000;

jlong steadyNanos() noexcept {
    using namespace std::chrono;
    static_assert(steady_clock::is_steady, "CPU timing requires a monotonic clock");
    return static_cast<jlong>(duration_cast<nanoseconds>(steady_clock::now().time_since_epoch()).count());
}

const char* submitFrame(Preview& p,std::array<uint8_t,Atlas::bytes>* proof,
                        const vesper::atlas::PushRows& rows=vesper::atlas::DiagnosticRows,
                        TimingSample* timing=nullptr) {
    const auto cmd = p.command;
    const auto q = p.queue;

    uint32_t index = 0;
    if (timing) (*timing)[0] = steadyNanos();
    const auto acquired = vkAcquireNextImageKHR(p.device, p.swap, acquireWaitNanos, VK_NULL_HANDLE, p.acquire, &index);
    if (acquired == VK_TIMEOUT || acquired == VK_NOT_READY) return "Retry: no image acquired";
    if (acquired == VK_ERROR_OUT_OF_DATE_KHR || acquired == VK_ERROR_SURFACE_LOST_KHR) return "Retry: surface changed";
    if (acquired != VK_SUBOPTIMAL_KHR) check(acquired, "Image acquire");
    p.acquirePending = true;
    // No internal retries in diagnostics. If a fence times out, retire rather
    // than reuse the session. Retirement may still have to wait on the driver.
    const auto ready = vkWaitForFences(p.device, 1, &p.acquire, VK_TRUE, timing ? fenceWaitNanos : UINT64_MAX);
    if (ready == VK_SUCCESS || ready == VK_ERROR_DEVICE_LOST) p.acquirePending = false;
    check(ready, "Acquire completion");
    if (timing) (*timing)[1] = steadyNanos();
    if (index >= p.imageCount) return "Unavailable: invalid image index";
    check(vkResetFences(p.device, 1, &p.acquire), "Reset acquire fence");
    check(vkResetCommandPool(p.device, p.pool, 0), "Reset preview commands");

    VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
    begin.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT; check(vkBeginCommandBuffer(cmd, &begin), "Begin clear");
    if(p.hasAtlas) p.atlas.record(cmd,p.images[index],p.extent,rows,proof != nullptr);
    else {
    VkImageMemoryBarrier image{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
    image.srcQueueFamilyIndex = image.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    image.image = p.images[index]; image.subresourceRange = { VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1 };
    image.oldLayout = VK_IMAGE_LAYOUT_UNDEFINED; image.newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
    image.dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
    vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 0, nullptr, 0, nullptr, 1, &image);
    VkClearColorValue violet{};
    violet.float32[0] = .17f; violet.float32[1] = .06f; violet.float32[2] = .32f; violet.float32[3] = 1;
    vkCmdClearColorImage(cmd, p.images[index], image.newLayout, &violet, 1, &image.subresourceRange);
    image.oldLayout = image.newLayout; image.newLayout = VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;
    image.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT; image.dstAccessMask = 0;
    vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, 0, 0, nullptr, 0, nullptr, 1, &image);
    }
    check(vkEndCommandBuffer(cmd), "Finish preview");
    VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO};
    submit.commandBufferCount = 1; submit.pCommandBuffers = &cmd;
    submit.signalSemaphoreCount = 1; submit.pSignalSemaphores = &p.handoff[index];
    check(vkQueueSubmit(q, 1, &submit, p.rendered), "Clear submission");
    p.submitted = true;
    VkPresentInfoKHR present{VK_STRUCTURE_TYPE_PRESENT_INFO_KHR};
    present.waitSemaphoreCount = 1; present.pWaitSemaphores = &p.handoff[index];
    present.swapchainCount = 1; present.pSwapchains = &p.swap; present.pImageIndices = &index;
    const auto result = vkQueuePresentKHR(q, &present);
    if (timing) (*timing)[2] = steadyNanos();
    if (result == VK_ERROR_OUT_OF_DATE_KHR || result == VK_ERROR_SURFACE_LOST_KHR) return "Retry: present surface changed";
    if (result != VK_SUBOPTIMAL_KHR) check(result, "Queue present");
    check(vkWaitForFences(p.device, 1, &p.rendered, VK_TRUE, fenceWaitNanos), "Clear completion");
    if (timing) (*timing)[3] = steadyNanos();
    check(vkResetFences(p.device, 1, &p.rendered), "Reset completion fence");
    if(p.hasAtlas && proof) {
        void* mapped=nullptr;
        check(vkMapMemory(p.device,p.atlas.readMemory,0,Atlas::bytes,0,&mapped),"Map actual Vulkan atlas");
        std::memcpy(proof->data(),mapped,proof->size());
        vkUnmapMemory(p.device,p.atlas.readMemory);
        return "Vulkan atlas queued";
    }
    if (timing) return timingQueued;
    return result == VK_SUBOPTIMAL_KHR || acquired == VK_SUBOPTIMAL_KHR ? "Vulkan present queued (suboptimal)" : "Vulkan present queued";
}
const char* draw(Preview& preview,const std::vector<uint32_t>* program,std::array<uint8_t,Atlas::bytes>* proof,
                 const vesper::atlas::PushRows& rows=vesper::atlas::DiagnosticRows) {
    if (const auto failure = initialize(preview, program)) return failure;
    return submitFrame(preview, proof, rows);
}

bool readFrameRows(JNIEnv* env,jobject frame,jint offset,jint length,jint x,jint y,
                   vesper::atlas::PushRows& rows) noexcept {
    if (!frame || offset < 0 || length < EIDOLITH_FRAME_V1_HEADER_SIZE ||
        length > EIDOLITH_FRAME_V1_MAX_OUTPUT) return false;
    const auto capacity=env->GetDirectBufferCapacity(frame);
    if (capacity<0 || offset>capacity || length>capacity-offset) return false;
    const auto* bytes=static_cast<const std::uint8_t*>(env->GetDirectBufferAddress(frame));
    // Ref remains live throughout this synchronous decode. Retain only the
    // 16-byte value. This also accepts read-only direct ByteBuffers.
    return bytes && eidolith::strata::frameRows(bytes+offset,static_cast<std::size_t>(length),x,y,rows);
}
}  // namespace

extern "C" JNIEXPORT jstring JNICALL Java_com_shamelessabyss_vesperwake_WsiPreviewActivity_presentOnce(
    JNIEnv* env, jobject, jobject surface) {
    if (!surface) return env->NewStringUTF("Unavailable: missing texture");
    try {
        const char* message = nullptr;
        {
            Preview preview;
            preview.window = ANativeWindow_fromSurface(env, surface);
            if (env->ExceptionCheck()) return nullptr;
            if (!preview.window) return env->NewStringUTF("Unavailable: unowned native window");
            message = draw(preview,nullptr,nullptr);
        }
        return env->NewStringUTF(message);
    } catch (const std::exception& failure) {
        char message[176];
        std::snprintf(message, sizeof(message), "Unavailable: %s", failure.what());
        return env->NewStringUTF(message);
    } catch (...) {
        return env->NewStringUTF("Unavailable: unknown native error");
    }
}

namespace {
jstring presentAtlas(JNIEnv* env,jobject surface,jbyteArray spirv,jbyteArray proof,
                     const vesper::atlas::PushRows& rows) {
    if(!surface || !spirv || !proof) return env->NewStringUTF("Unavailable: missing atlas arguments");
    try {
        const auto size=env->GetArrayLength(spirv);
        if(size<20 || size>65536 || size%4!=0 || env->GetArrayLength(proof)!=static_cast<jsize>(Atlas::bytes))
            return env->NewStringUTF("Unavailable: bounded SPIR-V or proof length");
        std::vector<uint32_t> words(static_cast<size_t>(size)/sizeof(uint32_t));
        env->GetByteArrayRegion(spirv,0,size,reinterpret_cast<jbyte*>(words.data()));
        if(env->ExceptionCheck()) return nullptr;
        if(words[0]!=0x07230203) return env->NewStringUTF("Unavailable: invalid SPIR-V header");
        std::array<uint8_t,Atlas::bytes> result{};
        const char* outcome=nullptr;
        {
            Preview instance;
            instance.window=ANativeWindow_fromSurface(env,surface);
            if(env->ExceptionCheck()) return nullptr;
            if(!instance.window) return env->NewStringUTF("Unavailable: missing atlas window");
            outcome=draw(instance,&words,&result,rows);
        }
        if(std::strcmp(outcome,"Vulkan atlas queued")==0) {
            env->SetByteArrayRegion(proof,0,Atlas::bytes,reinterpret_cast<const jbyte*>(result.data()));
            if(env->ExceptionCheck()) return nullptr;
        }
        return env->NewStringUTF(outcome);
    } catch(const std::exception& failure) {
        char details[176]; std::snprintf(details,sizeof(details),"Unavailable: %s",failure.what());
        return env->NewStringUTF(details);
    } catch(...) {
        return env->NewStringUTF("Unavailable: Vulkan atlas error");
    }
}
}  // namespace

extern "C" JNIEXPORT jstring JNICALL Java_com_shamelessabyss_vesperwake_WsiPreviewActivity_presentAtlas(
    JNIEnv* env,jobject,jobject surface,jbyteArray spirv,jbyteArray proof) {
    return presentAtlas(env,surface,spirv,proof,vesper::atlas::DiagnosticRows);
}

// Instrumentation-only entry in the opt-in debug WSI APK. Fail before any
// native-window/Vulkan acquisition, and never fall back to the canned grid.
extern "C" JNIEXPORT jstring JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithStrataPresentation_nativePresent(
    JNIEnv* env,jclass,jobject surface,jbyteArray spirv,jbyteArray proof,
    jobject frame,jint offset,jint length,jint x,jint y) {
    vesper::atlas::PushRows rows{};
    if (!readFrameRows(env,frame,offset,length,x,y,rows))
        return env->ExceptionCheck() ? nullptr : env->NewStringUTF("Unavailable: invalid EDF1 frame or crop");
    return presentAtlas(env,surface,spirv,proof,rows);
}


namespace {
// Only the opt-in lab holds a session. The Java owner must open, submit and
// close on the same serialized worker, and close before releasing its texture.
thread_local std::unique_ptr<Preview> strataSession;
constexpr const char* sessionReady = "Vulkan session ready";
constexpr const char* atlasQueued = "Vulkan atlas queued";

jstring sessionError(JNIEnv* env, const std::exception& failure) {
    char details[176];
    std::snprintf(details, sizeof(details), "Unavailable: %s", failure.what());
    return env->NewStringUTF(details);
}
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithStrataPresentation_nativeOpenSession(
    JNIEnv* env,jclass,jobject surface,jbyteArray spirv) {
    if (strataSession) return env->NewStringUTF("Unavailable: session already open on worker");
    if (!surface || !spirv) return env->NewStringUTF("Unavailable: missing session arguments");
    try {
        const auto size = env->GetArrayLength(spirv);
        if (size < 20 || size > 65536 || size % 4 != 0)
            return env->NewStringUTF("Unavailable: bounded SPIR-V length");
        std::vector<uint32_t> words(static_cast<size_t>(size)/sizeof(uint32_t));
        env->GetByteArrayRegion(spirv,0,size,reinterpret_cast<jbyte*>(words.data()));
        if (env->ExceptionCheck()) return nullptr;
        if (words[0] != 0x07230203) return env->NewStringUTF("Unavailable: invalid SPIR-V header");
        auto session = std::make_unique<Preview>();
        session->window = ANativeWindow_fromSurface(env,surface);
        if (env->ExceptionCheck()) return nullptr;
        if (!session->window) return env->NewStringUTF("Unavailable: missing atlas window");
        if (const auto failure = initialize(*session,&words,false,true)) return env->NewStringUTF(failure);
        // A JNI allocation failure must not leave a session installed.
        auto reply = env->NewStringUTF(sessionReady);
        if (reply) strataSession = std::move(session);
        return reply;
    } catch (const std::exception& failure) {
        return sessionError(env,failure);
    } catch (...) {
        return env->NewStringUTF("Unavailable: Vulkan session open error");
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithStrataPresentation_nativePresentSession(
    JNIEnv* env,jclass,jbyteArray proof,jobject frame,jint offset,jint length,jint x,jint y) {
    if (!strataSession) return env->NewStringUTF("Unavailable: no session on worker");
    vesper::atlas::PushRows rows{};
    if (!readFrameRows(env,frame,offset,length,x,y,rows))
        return env->ExceptionCheck() ? nullptr : env->NewStringUTF("Unavailable: invalid EDF1 frame or crop");
    if (!proof || env->GetArrayLength(proof) != static_cast<jsize>(Atlas::bytes))
        return env->NewStringUTF("Unavailable: bounded proof length");
    try {
        std::array<uint8_t,Atlas::bytes> result{};
        const auto outcome = submitFrame(*strataSession,&result,rows);
        if (std::strcmp(outcome,atlasQueued) == 0) {
            env->SetByteArrayRegion(proof,0,Atlas::bytes,reinterpret_cast<const jbyte*>(result.data()));
            if (env->ExceptionCheck()) return nullptr;
        } else if (std::strcmp(outcome,"Retry: no image acquired") != 0) {
            // An acquired-but-unpresented image or surface loss ends the session.
            strataSession.reset();
        }
        return env->NewStringUTF(outcome);
    } catch (const std::exception& failure) {
        strataSession.reset();
        return sessionError(env,failure);
    } catch (...) {
        strataSession.reset();
        return env->NewStringUTF("Unavailable: Vulkan session submit error");
    }
}

// Serial, one frame per call. The worker owner cancels by ceasing submission
// and closing the held session; never force-destroy an in-use GPU resource.
// Capture CPU observations only, never GPU duration or screen presentation.
extern "C" JNIEXPORT jstring JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithStrataPresentation_nativePresentTiming(
    JNIEnv* env,jclass,jlongArray timestamps,jobject frame,jint offset,jint length,jint x,jint y) {
    if (!strataSession) return env->NewStringUTF("Unavailable: no session on worker");
    vesper::atlas::PushRows rows{};
    if (!readFrameRows(env,frame,offset,length,x,y,rows))
        return env->ExceptionCheck() ? nullptr : env->NewStringUTF("Unavailable: invalid EDF1 frame or crop");
    TimingSample sample{};
    if (!timestamps || env->GetArrayLength(timestamps) != static_cast<jsize>(sample.size()))
        return env->NewStringUTF("Unavailable: bounded timing length");
    try {
        const auto outcome = submitFrame(*strataSession,nullptr,rows,&sample);
        if (outcome == timingQueued) {
            auto reply = env->NewStringUTF(outcome);
            if (!reply) return nullptr;
            env->SetLongArrayRegion(timestamps,0,static_cast<jsize>(sample.size()),sample.data());
            return env->ExceptionCheck() ? nullptr : reply;
        }
        if (std::strcmp(outcome,"Retry: no image acquired") != 0) strataSession.reset();
        return env->NewStringUTF(outcome);
    } catch (const std::exception& failure) {
        strataSession.reset();
        return sessionError(env,failure);
    } catch (...) {
        strataSession.reset();
        return env->NewStringUTF("Unavailable: Vulkan timing submit error");
    }
}

#if defined(VESPER_EIDOLITH_WSI_IDENTITY) && VESPER_EIDOLITH_WSI_IDENTITY
extern "C" JNIEXPORT jstring JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithStrataPresentation_nativeSessionIdentity(
    JNIEnv* env,jclass) {
    if (!strataSession || !strataSession->timingIdentity.front()) return nullptr;
    return env->NewStringUTF(strataSession->timingIdentity.data()); // ASCII copy, no handle.
}
#endif

extern "C" JNIEXPORT void JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithStrataPresentation_nativeCloseSession(
    JNIEnv*,jclass) {
    strataSession.reset();
}

#if defined(VESPER_EIDOLITH_WIDE_PROOF) && VESPER_EIDOLITH_WIDE_PROOF
#include "eidolith_wide_viewport_wsi.hpp"
#endif

#if defined(VESPER_EIDOLITH_AHB_WITNESS) && VESPER_EIDOLITH_AHB_WITNESS
namespace {
struct AndroidWitnessCall {
    std::unique_ptr<Preview> preview;
    std::unique_ptr<eidolith::ahb::Witness> witness;
    eidolith::ahb::Buffer published;
    bool delivered{};
};
// One process-wide test. A timed-out driver may retain exactly one resource
// chain until disposable instrumentation process death, never block teardown.
thread_local AndroidWitnessCall* androidWitnessCall{};
struct ReleaseAdmission {
    bool assigned{};
    ~ReleaseAdmission() { if (!assigned) (void)androidWitnessAdmission.retire(true, true); }
};
}
namespace {
jint beginAndroidWitness(JNIEnv* env,jobject surface,const std::uint8_t* bank=nullptr,
                         const std::int32_t* descriptors=nullptr, bool exportSentinel=false) {
    if (!surface || !androidWitnessAdmission.claim()) return -1;
    ReleaseAdmission admission;
    try {
        auto call = std::make_unique<AndroidWitnessCall>();
        call->preview = std::make_unique<Preview>();
        auto& p = *call->preview;
        p.window = ANativeWindow_fromSurface(env, surface);
        if (env->ExceptionCheck() || !p.window) return -1;
        // Disabled in every normal build. The fallback still calls the original
        // 1.0 preview path on the same valid window in the test worker.
        bool bufferUnsupported = false;
        const char* initFailure{};
        try {
            initFailure = initialize(p, nullptr, false, false, &bufferUnsupported);
        } catch (...) {
            return -2;
        }
        if (initFailure) return bufferUnsupported ? 0 : -2;
        const eidolith::ahb::Context context{p.instance,p.physical,p.device,p.queue,p.graphicsFamily,true,true,true};
        call->witness = std::make_unique<eidolith::ahb::Witness>(context);
#if defined(VESPER_EIDOLITH_AHB_EXPORT_SMOKE) && VESPER_EIDOLITH_AHB_EXPORT_SMOKE
        const auto result = exportSentinel ? call->witness->startExportSentinel() :
#else
        (void)exportSentinel;
        const auto result =
#endif
            bank ? call->witness->startTerrain(bank, eidolith::chunk_copy::atlasBytes,
                    descriptors, eidolith::chunk_copy::slotCount) : call->witness->start(9, 7);
        if (result == eidolith::ahb::Result::unsupported) return 0;
        if (result == eidolith::ahb::Result::invalidInput) return -3;
        if (result != eidolith::ahb::Result::pending) return -1;
        androidWitnessCall = call.release();
        admission.assigned = true;
        return 1;
    } catch (...) { return -1; }
}

}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithAhbBridge_nativeBegin(JNIEnv* env,jclass,jobject surface) {
    return beginAndroidWitness(env, surface);
}

#if defined(VESPER_EIDOLITH_AHB_EXPORT_SMOKE) && VESPER_EIDOLITH_AHB_EXPORT_SMOKE
extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithAhbBridge_nativeBeginExportSmoke(JNIEnv* env,jclass,jobject surface) {
    return beginAndroidWitness(env,surface,nullptr,nullptr,true);
}
#endif

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithAhbBridge_nativeBeginTerrain(
        JNIEnv* env,jclass,jobject surface,jobject pixels,jintArray descriptors) {
    using namespace eidolith::chunk_copy;
    if (!surface || !pixels || !descriptors || env->GetArrayLength(descriptors) != static_cast<jsize>(slotCount) ||
        env->GetDirectBufferCapacity(pixels) != static_cast<jlong>(atlasBytes)) return -3;
    const auto* bytes = static_cast<const std::uint8_t*>(env->GetDirectBufferAddress(pixels));
    if (!bytes || env->ExceptionCheck()) return -3;
    std::array<jint, slotCount> inbound{};
    env->GetIntArrayRegion(descriptors, 0, static_cast<jsize>(inbound.size()), inbound.data());
    if (env->ExceptionCheck()) return -3;
    std::array<std::int32_t, slotCount> ids{};
    for (std::size_t i = 0; i < ids.size(); ++i) ids[i] = inbound[i];
    Plan checked;
    if (!plan(ids.data(), ids.size(), atlasWidth, atlasHeight, chunkSide, chunkSide, checked)) return -3;
    return beginAndroidWitness(env, surface, bytes, ids.data());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithAhbBridge_nativePoll(JNIEnv*,jclass) {
    if (!androidWitnessCall) return -1;
    if (androidWitnessCall->published) return 1;
    const auto result = androidWitnessCall->witness->tryPublish(androidWitnessCall->published);
    if (result == eidolith::ahb::Result::pending) return 0;
    return result == eidolith::ahb::Result::ready ? 1 : -1;
}

extern "C" JNIEXPORT jobject JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithAhbBridge_nativeTake(JNIEnv* env,jclass) {
    if (!androidWitnessCall || !androidWitnessCall->published || androidWitnessCall->delivered) return nullptr;
    androidWitnessCall->delivered = true;
    // Android creates a Java wrapper with its own native ref; close it in test.
    return AHardwareBuffer_toHardwareBuffer(env, androidWitnessCall->published.get());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithAhbBridge_nativeEnd(JNIEnv*,jclass) {
    auto* call = androidWitnessCall;
    androidWitnessCall = nullptr;
    if (!call) return androidWitnessAdmission.retire(false, true) ? JNI_TRUE : JNI_FALSE;
    // A still in-flight image cannot legally be destroyed. Do not block the
    // worker or offer new Vulkan work after failure; the isolated lab process
    // retains at most this one chain until it terminates.
    if (!call->witness->safeToClose()) {
        (void)androidWitnessAdmission.retire(true, false);
        return JNI_FALSE;
    }
    delete call;
    return androidWitnessAdmission.retire(true, true) ? JNI_TRUE : JNI_FALSE;
}

namespace {
struct Bench {
    std::unique_ptr<Preview> device;
    std::unique_ptr<eidolith::atlas::RetainedVulkanAtlas> atlas;
    std::unique_ptr<eidolith::ahb::Witness> job;
    bool beganBank{};
#if defined(VESPER_EIDOLITH_AHB_EXPORT_TERRAIN) && VESPER_EIDOLITH_AHB_EXPORT_TERRAIN
    bool exportTerrain{};
    eidolith::ahb::Buffer output;
#endif
};
thread_local Bench* androidBench{};
}
namespace {
jint openBench(JNIEnv* env,jobject surface,bool exportTerrain=false) {
    if (!surface || !androidWitnessAdmission.claim()) return -1;
    ReleaseAdmission admission;
    try {
        auto bench = std::make_unique<Bench>();
#if defined(VESPER_EIDOLITH_AHB_EXPORT_TERRAIN) && VESPER_EIDOLITH_AHB_EXPORT_TERRAIN
        bench->exportTerrain=exportTerrain;
#else
        (void)exportTerrain;
#endif
        bench->device = std::make_unique<Preview>();
        auto& p = *bench->device;
        p.window = ANativeWindow_fromSurface(env, surface);
        if (!p.window || env->ExceptionCheck()) return -1;
        bool unsupported = false;
        const char* failure{};
        try { failure = initialize(p, nullptr, false, false, &unsupported); }
        catch (...) { return -2; }
        if (failure) return unsupported ? 0 : -2;
        bench->atlas = std::make_unique<eidolith::atlas::RetainedVulkanAtlas>(
            eidolith::atlas::VulkanOwner{p.physical,p.device,p.queue,p.graphicsFamily},
            eidolith::atlas::Epoch{1,1});
        androidBench = bench.release();
        admission.assigned = true;
        return 1;
    } catch (...) { return -2; }
}
}
extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithAhbBridge_nativeBenchOpen(JNIEnv* env,jclass,jobject surface) {
    return openBench(env,surface);
}
#if defined(VESPER_EIDOLITH_AHB_EXPORT_TERRAIN) && VESPER_EIDOLITH_AHB_EXPORT_TERRAIN
extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithAhbBridge_nativeExportTerrainOpen(JNIEnv* env,jclass,jobject surface) {
    return openBench(env,surface,true);
}
#endif

extern "C" JNIEXPORT jstring JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithAhbBridge_nativeBenchDescribe(JNIEnv* env,jclass) {
    const auto* bench = androidBench;
    if (!bench) return nullptr;
    const auto& p = *bench->device;
    VkPhysicalDeviceProperties core{};
    vkGetPhysicalDeviceProperties(p.physical, &core);
    char name[97]{};
    for (std::size_t i = 0; i < sizeof(name) - 1 && core.deviceName[i]; ++i) {
        const auto ch = static_cast<unsigned char>(core.deviceName[i]);
        name[i] = ch >= 32 && ch < 127 && ch != ';' && ch != '=' ? static_cast<char>(ch) : '_';
    }
    std::array<VkQueueFamilyProperties, 64> queues{};
    uint32_t count = 0;
    vkGetPhysicalDeviceQueueFamilyProperties(p.physical, &count, nullptr);
    if (count > queues.size() || p.graphicsFamily >= count) return nullptr;
    vkGetPhysicalDeviceQueueFamilyProperties(p.physical, &count, queues.data());
    if (p.graphicsFamily >= count) return nullptr;

    // Query driver ID only when the selected physical device reports core or
    // extension support. The application's active context is still Vulkan 1.1.
    bool hasDriverProperties = core.apiVersion >= VK_API_VERSION_1_2;
    std::array<VkExtensionProperties, 512> available{};
    if (!hasDriverProperties) {
        uint32_t supported = 0;
        if (vkEnumerateDeviceExtensionProperties(p.physical, nullptr, &supported, nullptr) == VK_SUCCESS &&
            supported && supported <= available.size() &&
            vkEnumerateDeviceExtensionProperties(p.physical, nullptr, &supported, available.data()) == VK_SUCCESS)
            for (uint32_t i = 0; i < supported; ++i)
                hasDriverProperties |= std::strcmp(available[i].extensionName, VK_KHR_DRIVER_PROPERTIES_EXTENSION_NAME) == 0;
    }
    char driverId[32] = "not reported";
    if (hasDriverProperties) {
        const auto query = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties2>(
            vkGetInstanceProcAddr(p.instance, "vkGetPhysicalDeviceProperties2"));
        if (query) {
            VkPhysicalDeviceDriverProperties driver{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DRIVER_PROPERTIES};
            VkPhysicalDeviceProperties2 props{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2};
            props.pNext = &driver;
            query(p.physical, &props);
            if (driver.driverID) std::snprintf(driverId, sizeof(driverId), "%u", static_cast<unsigned>(driver.driverID));
        }
    }
    char line[448]{};
    std::snprintf(line, sizeof(line),
        "device=%s; physicalApi=%u.%u.%u; contextApi=1.1; vendorId=0x%04x; deviceId=0x%04x; driverVersion=0x%08x; "
        "driverId=%s; queueFamily=%u; timestampValidBits=%u; timestampPeriodNs=%.4f; AHB+FOREIGN=enabled",
        name[0] ? name : "unnamed Vulkan device", VK_API_VERSION_MAJOR(core.apiVersion), VK_API_VERSION_MINOR(core.apiVersion),
        VK_API_VERSION_PATCH(core.apiVersion), core.vendorID, core.deviceID, core.driverVersion, driverId,
        p.graphicsFamily, queues[p.graphicsFamily].timestampValidBits, static_cast<double>(core.limits.timestampPeriod));
    return env->NewStringUTF(line);
}
extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithAhbBridge_nativeBenchSubmit(
        JNIEnv* env,jclass,jobject pixels,jintArray descriptors) {
    auto* bench = androidBench;
    using namespace eidolith::chunk_copy;
    if (!bench || bench->job || !descriptors ||
        (pixels != nullptr) == bench->beganBank ||
        env->GetArrayLength(descriptors) != static_cast<jsize>(slotCount)) return -1;
    const std::uint8_t* bank{};
    if (pixels) {
        if (env->GetDirectBufferCapacity(pixels) != static_cast<jlong>(atlasBytes)) return -1;
        bank = static_cast<const std::uint8_t*>(env->GetDirectBufferAddress(pixels));
        if (!bank || env->ExceptionCheck()) return -1;
    }
    std::array<jint, slotCount> inbound{};
    env->GetIntArrayRegion(descriptors, 0, static_cast<jsize>(inbound.size()), inbound.data());
    if (env->ExceptionCheck()) return -1;
    std::array<std::int32_t, slotCount> ids{};
    for (std::size_t i = 0; i < ids.size(); ++i) ids[i] = inbound[i];
    Plan checked;
    if (!plan(ids.data(), ids.size(), atlasWidth, atlasHeight, chunkSide, chunkSide, checked)) return -1;
    try {
        const auto& p = *bench->device;
        auto job = std::make_unique<eidolith::ahb::Witness>(eidolith::ahb::Context{
            p.instance,p.physical,p.device,p.queue,p.graphicsFamily,true,true,true});
#if defined(VESPER_EIDOLITH_AHB_EXPORT_TERRAIN) && VESPER_EIDOLITH_AHB_EXPORT_TERRAIN
        const auto outcome = bench->exportTerrain ?
            job->startExportTerrain(*bench->atlas,{1,1},bank,bank?atlasBytes:0,ids.data(),ids.size()) :
#else
        const auto outcome =
#endif
            job->startTerrainRetained(*bench->atlas, {1,1}, bank, bank ? atlasBytes : 0,
                                                       ids.data(), ids.size());
        if (outcome == eidolith::ahb::Result::unsupported) return 0;
        if (outcome == eidolith::ahb::Result::deviceLost) {
            job.reset();
            androidBench = nullptr;
            delete bench;
            (void)androidWitnessAdmission.retire(true, false);
            return -3;
        }
        if (outcome != eidolith::ahb::Result::pending) return -1;
        bench->beganBank = true;
        bench->job = std::move(job);
        return 1;
    } catch (...) { return -1; }
}
extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithAhbBridge_nativeBenchPoll(
        JNIEnv* env,jclass,jlongArray elapsed) {
    auto* bench = androidBench;
    if (!bench || !bench->job || !elapsed || env->GetArrayLength(elapsed) != 1) return -1;
    eidolith::ahb::Buffer completed;
    const auto outcome = bench->job->tryPublish(completed);
    if (outcome == eidolith::ahb::Result::pending) return 0;
    if (outcome == eidolith::ahb::Result::deviceLost) {
        androidBench = nullptr;
        delete bench;
        (void)androidWitnessAdmission.retire(true, false);
        return -3;
    }
    if (outcome != eidolith::ahb::Result::ready) return -1;
    const jlong measured = bench->job->observedFenceAgeNanos();
    bench->job.reset();
    env->SetLongArrayRegion(elapsed, 0, 1, &measured);
    return env->ExceptionCheck() || measured < 0 ? -1 : 1;
}
#if defined(VESPER_EIDOLITH_AHB_EXPORT_TERRAIN) && VESPER_EIDOLITH_AHB_EXPORT_TERRAIN
extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithAhbBridge_nativeExportTerrainPoll(JNIEnv*,jclass) {
    auto* bench=androidBench;
    if (!bench || !bench->exportTerrain || !bench->job) return -1;
    if (bench->output) return 1;
    const auto outcome=bench->job->tryPublish(bench->output);
    if (outcome==eidolith::ahb::Result::ready) return 1;
    if (outcome==eidolith::ahb::Result::pending) return 0;
    if (outcome==eidolith::ahb::Result::deviceLost) {
        androidBench=nullptr;
        delete bench;
        (void)androidWitnessAdmission.retire(true,false);
        return -3;
    }
    return -1;
}
extern "C" JNIEXPORT jobject JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithAhbBridge_nativeExportTerrainTake(JNIEnv* env,jclass) {
    auto* bench=androidBench;
    if (!bench || !bench->exportTerrain || !bench->job || !bench->output) return nullptr;
    const auto buffer=AHardwareBuffer_toHardwareBuffer(env,bench->output.get());
    if (!buffer || env->ExceptionCheck()) return nullptr;
    bench->output.reset();
    bench->job.reset();
    return buffer;
}
extern "C" JNIEXPORT jboolean JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithAhbBridge_nativeExportTerrainStats(JNIEnv*,jclass,jint reused) {
    auto* bench=androidBench;
    return bench && bench->exportTerrain && !bench->job && reused>=0 &&
           bench->atlas->uploadedImages()==1 && bench->atlas->reusedChunks()==static_cast<uint64_t>(reused)
              ? JNI_TRUE : JNI_FALSE;
}
#endif
extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithAhbBridge_nativeBenchClose(JNIEnv*,jclass,jboolean quarantine) {
    auto* bench = androidBench;
    if (!bench) return -1;
    const bool drained = !bench->job || bench->job->safeToClose();
    if (!drained && !quarantine) return 0;
    androidBench = nullptr;
    const bool lost = drained && bench->job && bench->job->observedDeviceLoss();
    if (drained) delete bench;
    const bool reusable = drained && !quarantine && !lost;
    (void)androidWitnessAdmission.retire(true, reusable);
    return reusable ? 1 : -1;
}
#endif
