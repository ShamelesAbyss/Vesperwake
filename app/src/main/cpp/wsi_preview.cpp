#define VK_USE_PLATFORM_ANDROID_KHR 1
#include <android/native_window_jni.h>
#include <vulkan/vulkan.h>
#include <jni.h>
#include <algorithm>
#include <array>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include "wsi_atlas.hpp"
#include "eidolith_frame_strata.hpp"
#include <initializer_list>
#include <stdexcept>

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
    VkSwapchainKHR swap{};
    VkCommandPool pool{};
    VkFence acquire{}, rendered{};
    VkSemaphore handoff{};
    bool acquirePending{}, submitted{};
    Atlas atlas;
    ~Preview() {
        // Worker-only. An external WSI acquire is not covered by vkDeviceWaitIdle.
        if (device) {
            if (acquirePending) (void)vkWaitForFences(device, 1, &acquire, VK_TRUE, UINT64_MAX);
            if (submitted) (void)vkDeviceWaitIdle(device);
            atlas.release(device);
            if (handoff) vkDestroySemaphore(device, handoff, nullptr);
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
const char* draw(Preview& p,const std::vector<uint32_t>* program,std::array<uint8_t,Atlas::bytes>* proof,
                 const vesper::atlas::PushRows& rows=vesper::atlas::DiagnosticRows) {
    VkApplicationInfo app{VK_STRUCTURE_TYPE_APPLICATION_INFO};
    app.pApplicationName = "Vesperwake WSI preview"; app.apiVersion = VK_API_VERSION_1_0;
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
    for (uint32_t i = 0; i < count && !physical; ++i) {
        std::array<VkQueueFamilyProperties, 64> queues{};
        uint32_t total = 0;
        vkGetPhysicalDeviceQueueFamilyProperties(devices[i], &total, nullptr);
        if (total > queues.size()) continue;
        vkGetPhysicalDeviceQueueFamilyProperties(devices[i], &total, queues.data());
        for (uint32_t j = 0; j < total; ++j) {
            if (!queues[j].queueCount || !(queues[j].queueFlags & VK_QUEUE_GRAPHICS_BIT) ||
                (program && !(queues[j].queueFlags & VK_QUEUE_COMPUTE_BIT))) continue;
            VkBool32 supported = VK_FALSE;
            if (vkGetPhysicalDeviceSurfaceSupportKHR(devices[i], j, p.surface, &supported) == VK_SUCCESS && supported) {
                physical = devices[i]; family = j; break;
            }
        }
    }
    if (!physical) return "Unavailable: no graphics/present queue";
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
    VkExtent2D extent = caps.currentExtent;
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
    check(vkCreateDevice(physical, &init, nullptr, &p.device), "Swapchain device");
    VkQueue q{}; vkGetDeviceQueue(p.device, family, 0, &q);

    if(program && !p.atlas.setup(physical,p.device,format.format,*program,check))
        return "Unavailable: storage atlas, blit features, or coherent readback";
    VkSwapchainCreateInfoKHR swap{VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR};
    swap.surface = p.surface; swap.minImageCount = std::max(caps.minImageCount, 2u);
    if (caps.maxImageCount) swap.minImageCount = std::min(swap.minImageCount, caps.maxImageCount);
    if (swap.minImageCount > 16) return "Unavailable: swapchain image limit";
    swap.imageFormat = format.format; swap.imageColorSpace = format.colorSpace; swap.imageExtent = extent;
    swap.imageArrayLayers = 1; swap.imageUsage = VK_IMAGE_USAGE_TRANSFER_DST_BIT;
    swap.imageSharingMode = VK_SHARING_MODE_EXCLUSIVE; swap.preTransform = caps.currentTransform;
    swap.compositeAlpha = alpha; swap.presentMode = VK_PRESENT_MODE_FIFO_KHR; swap.clipped = VK_TRUE;
    check(vkCreateSwapchainKHR(p.device, &swap, nullptr, &p.swap), "Swapchain creation");
    std::array<VkImage, 16> images{};
    count = static_cast<uint32_t>(images.size());
    check(vkGetSwapchainImagesKHR(p.device, p.swap, &count, images.data()), "Bounded swapchain images");
    VkFenceCreateInfo fence{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
    check(vkCreateFence(p.device, &fence, nullptr, &p.acquire), "Acquire fence");
    check(vkCreateFence(p.device, &fence, nullptr, &p.rendered), "Completion fence");
    VkSemaphoreCreateInfo sem{VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO};
    check(vkCreateSemaphore(p.device, &sem, nullptr, &p.handoff), "Present semaphore");
    VkCommandPoolCreateInfo pool{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
    pool.queueFamilyIndex = family;
    check(vkCreateCommandPool(p.device, &pool, nullptr, &p.pool), "Command pool");
    VkCommandBufferAllocateInfo buffer{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
    buffer.commandPool = p.pool; buffer.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY; buffer.commandBufferCount = 1;
    VkCommandBuffer cmd{}; check(vkAllocateCommandBuffers(p.device, &buffer, &cmd), "Command buffer");

    uint32_t index = 0;
    const auto acquired = vkAcquireNextImageKHR(p.device, p.swap, 100'000'000, VK_NULL_HANDLE, p.acquire, &index);
    if (acquired == VK_TIMEOUT || acquired == VK_NOT_READY) return "Retry: no image acquired";
    if (acquired == VK_ERROR_OUT_OF_DATE_KHR || acquired == VK_ERROR_SURFACE_LOST_KHR) return "Retry: surface changed";
    if (acquired != VK_SUBOPTIMAL_KHR) check(acquired, "Image acquire");
    p.acquirePending = true;
    const auto ready = vkWaitForFences(p.device, 1, &p.acquire, VK_TRUE, UINT64_MAX);
    if (ready == VK_SUCCESS || ready == VK_ERROR_DEVICE_LOST) p.acquirePending = false;
    check(ready, "Acquire completion");
    if (index >= count) return "Unavailable: invalid image index";

    VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
    begin.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT; check(vkBeginCommandBuffer(cmd, &begin), "Begin clear");
    if(program) p.atlas.record(cmd,images[index],extent,rows);
    else {
    VkImageMemoryBarrier image{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
    image.srcQueueFamilyIndex = image.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    image.image = images[index]; image.subresourceRange = { VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1 };
    image.oldLayout = VK_IMAGE_LAYOUT_UNDEFINED; image.newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
    image.dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
    vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 0, nullptr, 0, nullptr, 1, &image);
    VkClearColorValue violet{};
    violet.float32[0] = .17f; violet.float32[1] = .06f; violet.float32[2] = .32f; violet.float32[3] = 1;
    vkCmdClearColorImage(cmd, images[index], image.newLayout, &violet, 1, &image.subresourceRange);
    image.oldLayout = image.newLayout; image.newLayout = VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;
    image.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT; image.dstAccessMask = 0;
    vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, 0, 0, nullptr, 0, nullptr, 1, &image);
    }
    check(vkEndCommandBuffer(cmd), "Finish preview");
    VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO};
    submit.commandBufferCount = 1; submit.pCommandBuffers = &cmd;
    submit.signalSemaphoreCount = 1; submit.pSignalSemaphores = &p.handoff;
    check(vkQueueSubmit(q, 1, &submit, p.rendered), "Clear submission");
    p.submitted = true;
    VkPresentInfoKHR present{VK_STRUCTURE_TYPE_PRESENT_INFO_KHR};
    present.waitSemaphoreCount = 1; present.pWaitSemaphores = &p.handoff;
    present.swapchainCount = 1; present.pSwapchains = &p.swap; present.pImageIndices = &index;
    const auto result = vkQueuePresentKHR(q, &present);
    if (result == VK_ERROR_OUT_OF_DATE_KHR || result == VK_ERROR_SURFACE_LOST_KHR) return "Retry: present surface changed";
    if (result != VK_SUBOPTIMAL_KHR) check(result, "Queue present");
    check(vkWaitForFences(p.device, 1, &p.rendered, VK_TRUE, 500'000'000), "Clear completion");
    if(program && proof) {
        void* mapped=nullptr;
        check(vkMapMemory(p.device,p.atlas.readMemory,0,Atlas::bytes,0,&mapped),"Map actual Vulkan atlas");
        std::memcpy(proof->data(),mapped,proof->size());
        vkUnmapMemory(p.device,p.atlas.readMemory);
        return "Vulkan atlas queued";
    }
    return result == VK_SUBOPTIMAL_KHR || acquired == VK_SUBOPTIMAL_KHR ? "Vulkan present queued (suboptimal)" : "Vulkan present queued";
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
