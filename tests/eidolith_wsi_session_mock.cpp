// SPDX-License-Identifier: Apache-2.0
// Include the implementation to exercise the actual internal submission order
// and exported JNI functions, not a duplicated session state machine.
#include "wsi_preview.cpp"
#include <cstdlib>
#include <string>
#include <thread>

namespace {
template <typename T> T token(std::uintptr_t n) {
    return reinterpret_cast<T>(n);
}
void require(bool value, const char* reason) {
    if (!value) {
        std::fprintf(stderr, "EIDOLITH_SESSION_MOCK_FAIL: %s\n", reason);
        std::abort();
    }
}

const auto acquireFence=token<VkFence>(1), renderFence=token<VkFence>(2);
const std::array<VkSemaphore,2> semaphores{token<VkSemaphore>(3),token<VkSemaphore>(4)};
const std::array<VkImage,2> images{token<VkImage>(5),token<VkImage>(6)};
const auto window=token<ANativeWindow*>(7);
const auto pool=token<VkCommandPool>(8);
const auto command=token<VkCommandBuffer>(9);
const auto readback=token<VkDeviceMemory>(10);
const auto proofRef=token<jbyteArray>(11);
const auto frameRef=token<jobject>(12);
enum class Stage {
    Acquire, AcquireWait, AcquireReset, PoolReset, Begin, Record, Submit,
    Present, RenderWait, RenderReset, Map, Unmap, Publish,
};
constexpr std::array<std::uint32_t,5> route{1,0,1,1,0};
Stage stage=Stage::Acquire;
unsigned position{}, acquireCalls{}, releases{}, publications{};
std::uint32_t acquiredIndex{};
VkResult nextAcquire=VK_SUCCESS, nextPresent=VK_SUCCESS, nextRenderWait=VK_SUCCESS;
bool wrongProofLength{};
std::array<jbyte,Atlas::bytes> proof, mapped;
std::array<std::uint8_t,EIDOLITH_FRAME_V1_HEADER_SIZE+16> frame{};
thread_local std::string reply;
#if defined(VESPER_EIDOLITH_WSI_IDENTITY) && VESPER_EIDOLITH_WSI_IDENTITY
const auto chosenGpu=token<VkPhysicalDevice>(40);
unsigned propertiesQueries{};
bool malformedProperties{};
jstring sessionIdentity(JNIEnv* env) {
    return Java_com_shamelessabyss_vesperwake_eidolith_EidolithStrataPresentation_nativeSessionIdentity(env,nullptr);
}
#endif

void advance(Stage before,Stage after,const char* reason) {
    require(stage==before,reason);
    stage=after;
}
jstring JNICALL stringReply(JNIEnv*,const char* s) {
    reply=s; // JNI copies; never keep the pointer into a native stack buffer.
    return token<jstring>(13);
}
JNINativeInterface_ interface() {
    JNINativeInterface_ table{};
    table.NewStringUTF=stringReply;
    table.ExceptionCheck=[](JNIEnv*) -> jboolean { return JNI_FALSE; };
    table.GetArrayLength=[](JNIEnv*,jarray a) -> jsize {
        require(a==proofRef,"unexpected JNI array");
        return wrongProofLength ? static_cast<jsize>(proof.size()-1) : static_cast<jsize>(proof.size());
    };
    table.GetDirectBufferAddress=[](JNIEnv*,jobject b) -> void* {
        require(b==frameRef,"unexpected JNI direct buffer");
        return frame.data();
    };
    table.GetDirectBufferCapacity=[](JNIEnv*,jobject b) -> jlong {
        require(b==frameRef,"unexpected JNI buffer capacity request");
        return static_cast<jlong>(frame.size());
    };
    table.SetByteArrayRegion=[](JNIEnv*,jbyteArray a,jsize offset,jsize len,const jbyte* data) {
        advance(Stage::Publish,Stage::Acquire,"proof written before render completion and unmap");
        require(a==proofRef && offset==0 && len==static_cast<jsize>(proof.size()),"wrong proof write region");
        std::copy_n(data,proof.size(),proof.begin());
        ++publications;
        ++position;
    };
    return table;
}
void installLiveMock() {
    require(!strataSession,"test installed mock over live worker slot");
    strataSession=std::make_unique<Preview>();
    // Leave the logical device null: no real loader calls are allowed for
    // setup/teardown. Stub command entrypoints operate on these sentinels.
    auto& session=*strataSession;
    session.window=window;
    session.acquire=acquireFence;
    session.rendered=renderFence;
    session.pool=pool;
    session.command=command;
    session.imageCount=2;
    session.atlas.readMemory=readback;
    session.hasAtlas=true;
    std::copy(images.begin(),images.end(),session.images.begin());
    std::copy(semaphores.begin(),semaphores.end(),session.handoff.begin());
    stage=Stage::Acquire;
    position=0;
}
void submit(JNIEnv* env,jint len=static_cast<jint>(frame.size())) {
    Java_com_shamelessabyss_vesperwake_eidolith_EidolithStrataPresentation_nativePresentSession(
        env,nullptr,proofRef,frameRef,0,len,0,0);
}
void close(JNIEnv* env) {
    Java_com_shamelessabyss_vesperwake_eidolith_EidolithStrataPresentation_nativeCloseSession(env,nullptr);
}
void fillSentinel() { proof.fill(0x5a); }
void unchangedProof() {
    require(std::all_of(proof.begin(),proof.end(),[](jbyte b){ return b==0x5a; }),"rejected frame overwrote proof");
}
}

#if defined(VESPER_EIDOLITH_WSI_IDENTITY) && VESPER_EIDOLITH_WSI_IDENTITY
extern "C" void vkGetPhysicalDeviceProperties(VkPhysicalDevice gpu,VkPhysicalDeviceProperties* props) {
    require(gpu==chosenGpu && props,"identity queried a GPU other than live session selection");
    ++propertiesQueries;
    *props={};
    props->apiVersion=malformedProperties ? 0u : VK_API_VERSION_1_1;
    props->driverVersion=0x1020F0F0;
    props->vendorID=0x1234;
    props->deviceID=0x4321;
    props->deviceType=VK_PHYSICAL_DEVICE_TYPE_VIRTUAL_GPU;
    std::strcpy(props->deviceName,"Untrusted GPU name; must never enter JNI identity");
}
#endif

extern "C" VkResult vkAcquireNextImageKHR(VkDevice,VkSwapchainKHR,std::uint64_t wait,VkSemaphore sem,
                                          VkFence fence,std::uint32_t* acquired) {
    require(stage==Stage::Acquire && wait==100'000'000 && !sem && fence==acquireFence,"wrong acquire ordering or budget");
    ++acquireCalls;
    if (nextAcquire!=VK_SUCCESS) return nextAcquire;
    require(position<route.size(),"too many frames in mock route");
    acquiredIndex=route[position];
    *acquired=acquiredIndex;
    stage=Stage::AcquireWait;
    return VK_SUCCESS;
}
extern "C" VkResult vkWaitForFences(VkDevice,std::uint32_t count,const VkFence* fences,VkBool32 all,
                                    std::uint64_t wait) {
    require(count==1 && all==VK_TRUE,"wrong fence wait envelope");
    if (stage==Stage::AcquireWait) {
        require(*fences==acquireFence,"did not wait for reacquired image");
        stage=Stage::AcquireReset;
        return VK_SUCCESS;
    }
    require(stage==Stage::RenderWait && *fences==renderFence && wait==500'000'000,"wrong render fence or budget");
    if (nextRenderWait!=VK_SUCCESS) return nextRenderWait;
    stage=Stage::RenderReset;
    return VK_SUCCESS;
}
extern "C" VkResult vkResetFences(VkDevice,std::uint32_t count,const VkFence* fences) {
    require(count==1,"reset the wrong number of fences");
    if (stage==Stage::AcquireReset) {
        require(*fences==acquireFence,"wrong acquire fence reset");
        stage=Stage::PoolReset;
    } else {
        require(stage==Stage::RenderReset && *fences==renderFence,"render fence reset before wait");
        stage=Stage::Map;
    }
    return VK_SUCCESS;
}
extern "C" VkResult vkResetCommandPool(VkDevice,VkCommandPool value,VkCommandPoolResetFlags flags) {
    require(value==pool && flags==0,"did not reset the same reusable command pool");
    advance(Stage::PoolReset,Stage::Begin,"pool reset before acquisition");
    return VK_SUCCESS;
}
extern "C" VkResult vkBeginCommandBuffer(VkCommandBuffer value,const VkCommandBufferBeginInfo*) {
    require(value==command,"did not reuse command buffer");
    advance(Stage::Begin,Stage::Record,"began command buffer before pool reset");
    return VK_SUCCESS;
}
extern "C" void vkCmdPipelineBarrier(VkCommandBuffer value,VkPipelineStageFlags,VkPipelineStageFlags,
    VkDependencyFlags,std::uint32_t,const VkMemoryBarrier*,std::uint32_t,const VkBufferMemoryBarrier*,
    std::uint32_t,const VkImageMemoryBarrier*) { require(value==command && stage==Stage::Record,"barrier outside recording"); }
extern "C" void vkCmdBindPipeline(VkCommandBuffer,VkPipelineBindPoint,VkPipeline) {}
extern "C" void vkCmdBindDescriptorSets(VkCommandBuffer,VkPipelineBindPoint,VkPipelineLayout,std::uint32_t,
    std::uint32_t,const VkDescriptorSet*,std::uint32_t,const std::uint32_t*) {}
extern "C" void vkCmdPushConstants(VkCommandBuffer,VkPipelineLayout,VkShaderStageFlags,std::uint32_t,
    std::uint32_t,const void*) {}
extern "C" void vkCmdDispatch(VkCommandBuffer,std::uint32_t,std::uint32_t,std::uint32_t) {}
extern "C" void vkCmdCopyImageToBuffer(VkCommandBuffer,VkImage,VkImageLayout,VkBuffer,std::uint32_t,
    const VkBufferImageCopy*) {}
extern "C" void vkCmdBlitImage(VkCommandBuffer,VkImage,VkImageLayout,VkImage destination,VkImageLayout,
    std::uint32_t regionCount,const VkImageBlit* blit,VkFilter) {
    require(stage==Stage::Record && destination==images[acquiredIndex],"recorded the wrong acquired image");
    require(regionCount==1 && blit && strataSession &&
        blit->dstOffsets[1].x==static_cast<int32_t>(strataSession->extent.width) &&
        blit->dstOffsets[1].y==static_cast<int32_t>(strataSession->extent.height),
        "blit retained previous surface extent");
}
// The fallback clear path is not part of this persistent atlas mock.
extern "C" void vkCmdClearColorImage(VkCommandBuffer,VkImage,VkImageLayout,const VkClearColorValue*,
    std::uint32_t,const VkImageSubresourceRange*) { std::abort(); }
extern "C" VkResult vkEndCommandBuffer(VkCommandBuffer value) {
    require(value==command,"ended wrong command buffer");
    advance(Stage::Record,Stage::Submit,"command buffer ended out of order");
    return VK_SUCCESS;
}
extern "C" VkResult vkQueueSubmit(VkQueue,std::uint32_t count,const VkSubmitInfo* info,VkFence fence) {
    require(count==1 && fence==renderFence && info->commandBufferCount==1 && *info->pCommandBuffers==command,
            "wrong submission or reusable buffer/fence");
    require(info->signalSemaphoreCount==1 && *info->pSignalSemaphores==semaphores[acquiredIndex],
            "submission did not signal the acquired image's semaphore");
    advance(Stage::Submit,Stage::Present,"submitted before acquisition fence or command recording");
    return VK_SUCCESS;
}
extern "C" VkResult vkQueuePresentKHR(VkQueue,const VkPresentInfoKHR* info) {
    require(info->waitSemaphoreCount==1 && *info->pWaitSemaphores==semaphores[acquiredIndex] &&
            info->swapchainCount==1 && *info->pImageIndices==acquiredIndex,"present waited on wrong semaphore or image");
    advance(Stage::Present,Stage::RenderWait,"presented before submit");
    return nextPresent;
}
extern "C" VkResult vkMapMemory(VkDevice,VkDeviceMemory memory,VkDeviceSize offset,VkDeviceSize len,
                                  VkMemoryMapFlags,void** out) {
    require(memory==readback && offset==0 && len==mapped.size(),"mapped wrong readback");
    advance(Stage::Map,Stage::Unmap,"mapped before render fence completion");
    mapped.fill(static_cast<jbyte>(position+1));
    *out=mapped.data();
    return VK_SUCCESS;
}
extern "C" void vkUnmapMemory(VkDevice,VkDeviceMemory memory) {
    require(memory==readback,"unmapped wrong readback");
    advance(Stage::Unmap,Stage::Publish,"unmapped before map");
}
extern "C" ANativeWindow* ANativeWindow_fromSurface(JNIEnv*,jobject) { std::abort(); }
extern "C" std::int32_t ANativeWindow_getWidth(ANativeWindow*) { std::abort(); }
extern "C" std::int32_t ANativeWindow_getHeight(ANativeWindow*) { std::abort(); }
extern "C" void ANativeWindow_release(ANativeWindow* value) {
    require(value==window,"released wrong window");
    ++releases;
}
static unsigned admissionSwaps=0, atlasQueries=0;
static unsigned admissionDeviceDrops=0, admissionSurfaceDrops=0, admissionInstanceDrops=0;
extern "C" VkResult vkCreateInstance(const VkInstanceCreateInfo*,const VkAllocationCallbacks*,VkInstance* out){*out=token<VkInstance>(71);return VK_SUCCESS;}
extern "C" VkResult vkCreateAndroidSurfaceKHR(VkInstance,const VkAndroidSurfaceCreateInfoKHR*,const VkAllocationCallbacks*,VkSurfaceKHR* out){*out=token<VkSurfaceKHR>(72);return VK_SUCCESS;}
extern "C" VkResult vkEnumeratePhysicalDevices(VkInstance,uint32_t* count,VkPhysicalDevice* out){*count=1;if(out)*out=token<VkPhysicalDevice>(73);return VK_SUCCESS;}
extern "C" void vkGetPhysicalDeviceQueueFamilyProperties(VkPhysicalDevice,uint32_t* count,VkQueueFamilyProperties* out){*count=1;if(out){out->queueCount=1;out->queueFlags=VK_QUEUE_GRAPHICS_BIT|VK_QUEUE_COMPUTE_BIT;}}
extern "C" VkResult vkGetPhysicalDeviceSurfaceSupportKHR(VkPhysicalDevice,uint32_t,VkSurfaceKHR,VkBool32* out){*out=VK_TRUE;return VK_SUCCESS;}
extern "C" VkResult vkGetPhysicalDeviceSurfaceCapabilitiesKHR(VkPhysicalDevice,VkSurfaceKHR,VkSurfaceCapabilitiesKHR* out){
    *out={}; out->currentExtent={240,160}; out->minImageCount=2; out->maxImageCount=3;
    out->supportedUsageFlags=VK_IMAGE_USAGE_TRANSFER_DST_BIT;
    out->supportedCompositeAlpha=VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR;
    out->currentTransform=VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR;return VK_SUCCESS;
}
extern "C" VkResult vkGetPhysicalDeviceSurfaceFormatsKHR(VkPhysicalDevice,VkSurfaceKHR,uint32_t* count,VkSurfaceFormatKHR* out){
    *count=1;if(out)*out={VK_FORMAT_R8G8B8A8_UNORM,VK_COLOR_SPACE_SRGB_NONLINEAR_KHR};return VK_SUCCESS;
}
extern "C" VkResult vkCreateDevice(VkPhysicalDevice,const VkDeviceCreateInfo*,const VkAllocationCallbacks*,VkDevice* out){*out=token<VkDevice>(74);return VK_SUCCESS;}
extern "C" void vkGetDeviceQueue(VkDevice,uint32_t,uint32_t,VkQueue* out){*out=token<VkQueue>(75);}
extern "C" VkResult vkCreateSwapchainKHR(VkDevice,const VkSwapchainCreateInfoKHR* info,const VkAllocationCallbacks*,VkSwapchainKHR*){
    require(info->imageExtent.width==240 && info->imageExtent.height==160,"wrong rejected resize extent");
    ++admissionSwaps;return VK_ERROR_OUT_OF_DATE_KHR;
}
extern "C" void vkGetPhysicalDeviceFormatProperties(VkPhysicalDevice,VkFormat,VkFormatProperties* out){++atlasQueries;*out={};}
extern "C" void vkDestroyDevice(VkDevice,const VkAllocationCallbacks*){++admissionDeviceDrops;}
extern "C" void vkDestroySurfaceKHR(VkInstance,VkSurfaceKHR,const VkAllocationCallbacks*){++admissionSurfaceDrops;}
extern "C" void vkDestroyInstance(VkInstance,const VkAllocationCallbacks*){++admissionInstanceDrops;}

static void verifyResizeAdmissionOrder(){
    const auto priorReleases=releases;
    bool rejectedBySwapchain=false;
    try {
        Preview temp;
        temp.window=window;
        const std::vector<uint32_t> shader{0x07230203,0,0,0,0};
        (void)initialize(temp,&shader);
    } catch(const std::runtime_error& e) {
        rejectedBySwapchain=std::string(e.what()).find("Swapchain creation")!=std::string::npos;
    }
    require(atlasQueries==0,"invalidated resize reached atlas initialization before swapchain admission");
    require(rejectedBySwapchain && admissionSwaps==1,"invalidated candidate did not stop at native swapchain rejection");
    require(admissionDeviceDrops==1 && admissionSurfaceDrops==1 && admissionInstanceDrops==1 && releases==priorReleases+1,
        "partial candidate did not release device, surface, instance, and window exactly once");
    std::puts("EIDOLITH_RESIZE_ADMISSION_PASS: one rejected swapchain, zero atlas setup, each partial resource retired");
}

int main() {
    verifyResizeAdmissionOrder();
    releases=0;
    frame[0]='E'; frame[1]='D'; frame[2]='F'; frame[3]='1';
    frame[4]=4; frame[6]=4; frame[16]=16; // Valid all-air 4×4 EDF1; no draw indices.
    auto table=interface();
    JNIEnv_ env{&table};

#if defined(VESPER_EIDOLITH_WSI_IDENTITY) && VESPER_EIDOLITH_WSI_IDENTITY
    require(!sessionIdentity(&env),"identity escaped without an open session");
#endif
    fillSentinel();
    submit(&env);
    require(reply=="Unavailable: no session on worker","submit before open did not fail closed");
    unchangedProof();
    Java_com_shamelessabyss_vesperwake_eidolith_EidolithStrataPresentation_nativeOpenSession(
        &env,nullptr,nullptr,nullptr);
    require(reply=="Unavailable: missing session arguments" && !strataSession,"malformed open created a session");

    installLiveMock();
    const Preview* held=strataSession.get();
#if defined(VESPER_EIDOLITH_WSI_IDENTITY) && VESPER_EIDOLITH_WSI_IDENTITY
    const VkSurfaceFormatKHR observedFormat{VK_FORMAT_B8G8R8A8_UNORM,VK_COLOR_SPACE_SRGB_NONLINEAR_KHR};
    require(!sessionIdentity(&env),"uncaptured metadata appeared");
    strataSession->extent={128,96};
    captureTimingIdentity(*strataSession,chosenGpu,2,observedFormat);
    const std::string expectedTimingIdentity=
        "vkws1:004010001020f0f000001234000043210000000300000000000000020000002c000000000000008000000060";
    require(sessionIdentity(&env) && reply==expectedTimingIdentity,"JNI identity differs from observed numeric swapchain");
    require(sessionIdentity(&env) && reply==expectedTimingIdentity && propertiesQueries==1,
            "identity getter queried mutable hardware state instead of copying live-session token");
    malformedProperties=true;
    captureTimingIdentity(*strataSession,chosenGpu,2,observedFormat);
    require(!sessionIdentity(&env),"invalid selected properties retained stale token");
    malformedProperties=false;
    captureTimingIdentity(*strataSession,chosenGpu,2,observedFormat);
    require(sessionIdentity(&env) && reply==expectedTimingIdentity,"valid identity did not recover");
#endif
    Java_com_shamelessabyss_vesperwake_eidolith_EidolithStrataPresentation_nativeOpenSession(
        &env,nullptr,nullptr,nullptr);
    require(reply=="Unavailable: session already open on worker" && strataSession.get()==held,
            "duplicate open disturbed the live worker slot");
    std::thread foreign([]{
        auto foreignTable=interface();
        JNIEnv_ foreignEnv{&foreignTable};
#if defined(VESPER_EIDOLITH_WSI_IDENTITY) && VESPER_EIDOLITH_WSI_IDENTITY
        require(!sessionIdentity(&foreignEnv),"identity crossed worker threads");
#endif
        submit(&foreignEnv);
        require(reply=="Unavailable: no session on worker","another worker could submit to this session");
        close(&foreignEnv);
    });
    foreign.join();
    require(strataSession.get()==held,"another worker closed this session");

    submit(&env,static_cast<jint>(frame.size()-1));
    require(reply=="Unavailable: invalid EDF1 frame or crop" && strataSession.get()==held,"malformed EDF1 retired session");
    unchangedProof();
    wrongProofLength=true;
    submit(&env);
    require(reply=="Unavailable: bounded proof length" && strataSession.get()==held,"malformed proof retired session");
    wrongProofLength=false;
    unchangedProof();
    require(acquireCalls==0,"invalid inputs reached Vulkan acquisition");

    for (auto result : {VK_TIMEOUT,VK_NOT_READY}) {
        nextAcquire=result;
        submit(&env);
        require(reply=="Retry: no image acquired" && strataSession.get()==held,"retryable acquire retired session");
        unchangedProof();
    }
    nextAcquire=VK_SUCCESS;
    for (std::size_t i=0;i<route.size();++i) {
        fillSentinel();
        submit(&env);
        require(reply=="Vulkan atlas queued" && stage==Stage::Acquire && strataSession.get()==held,
                "successful frame did not preserve the same session");
        require(proof==mapped && proof.front()==static_cast<jbyte>(i+1),"published stale/wrong proof bytes");
    }
    require(publications==route.size(),"wrong successful proof count");
    close(&env);
    close(&env);
    require(releases==1 && !strataSession,"double close released more than once");
#if defined(VESPER_EIDOLITH_WSI_IDENTITY) && VESPER_EIDOLITH_WSI_IDENTITY
    require(!sessionIdentity(&env),"identity survived close");
#endif

    for (auto result : {VK_ERROR_OUT_OF_DATE_KHR,VK_ERROR_SURFACE_LOST_KHR,VK_ERROR_DEVICE_LOST}) {
        installLiveMock();
        fillSentinel();
        nextAcquire=result;
        submit(&env);
        require(reply==(result==VK_ERROR_DEVICE_LOST ? "Unavailable: Image acquire (VkResult -4)" :
            "Retry: surface changed") && !strataSession,"terminal acquire did not retire the slot");
        unchangedProof();
    }
    nextAcquire=VK_SUCCESS;
    for (auto result : {VK_ERROR_OUT_OF_DATE_KHR,VK_ERROR_SURFACE_LOST_KHR}) {
        installLiveMock();
        fillSentinel();
        nextPresent=result;
        submit(&env);
        require(reply=="Retry: present surface changed" && !strataSession,"terminal present did not retire the slot");
        unchangedProof();
    }
    nextPresent=VK_SUCCESS;
    installLiveMock();
    fillSentinel();
#if defined(VESPER_EIDOLITH_WSI_IDENTITY) && VESPER_EIDOLITH_WSI_IDENTITY
    strataSession->extent={96,128};
    captureTimingIdentity(*strataSession,chosenGpu,1,observedFormat);
    require(sessionIdentity(&env) && reply!=expectedTimingIdentity,"replacement session used a stale token");
#endif
    nextRenderWait=VK_TIMEOUT;
    submit(&env);
    require(reply=="Unavailable: Clear completion (VkResult 2)" && !strataSession,"render timeout did not retire slot");
    unchangedProof();
    submit(&env);
    require(reply=="Unavailable: no session on worker","post-retirement submit did not fail closed");
    require(releases==7 && publications==route.size(),"retirement leaked a mock window or published failure bytes");

    // Retire after resize, tolerate duplicate closes, then exercise the
    // first frame and exact resource ownership of the resized replacement.
    nextRenderWait = VK_SUCCESS;
    const auto beforeResizeReleases = releases;
    const auto beforeResizePublishes = publications;
    installLiveMock();
    fillSentinel();
    nextPresent = VK_ERROR_OUT_OF_DATE_KHR;
    submit(&env);
    require(!strataSession && reply == "Retry: present surface changed", "resize did not retire current session");
    unchangedProof();
    close(&env);
    close(&env);
    require(releases == beforeResizeReleases + 1, "duplicate resize retire released stale resources");
    nextPresent = VK_SUCCESS;
    installLiveMock();
    strataSession->extent = {192, 128};
    const auto* resized = strataSession.get();
    Java_com_shamelessabyss_vesperwake_eidolith_EidolithStrataPresentation_nativeOpenSession(
        &env, nullptr, nullptr, nullptr);
    require(reply == "Unavailable: session already open on worker" && strataSession.get() == resized,
            "duplicate open replaced resized session");
    submit(&env);
    require(strataSession.get() == resized && reply == "Vulkan atlas queued" &&
            publications == beforeResizePublishes + 1 && proof == mapped && stage == Stage::Acquire,
            "resized replacement did not produce fresh proof");
    close(&env);
    close(&env);
    require(!strataSession && releases == beforeResizeReleases + 2,
            "resized replacement was not released exactly once");
    std::puts("EIDOLITH_SESSION_RESIZE_MOCK_PASS: 192x128, two releases, one fresh proof");

#if defined(VESPER_EIDOLITH_WSI_IDENTITY) && VESPER_EIDOLITH_WSI_IDENTITY
    require(!sessionIdentity(&env),"identity survived terminal retirement");
    std::puts("EIDOLITH_SESSION_IDENTITY_MOCK_PASS: selected GPU queried, fixed bytes, worker/close/retirement guards");
#endif
    std::puts("EIDOLITH_SESSION_MOCK_PASS: 5 frames; indexed semaphores, JNI worker ownership, retries and 7 retirements");
    std::puts("Host call-order mock only: no Android surface, GPU pixels, pacing, or physical-device teardown verified.");
}
