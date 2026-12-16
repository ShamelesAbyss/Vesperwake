#define VK_NO_PROTOTYPES 1
#include <vulkan/vulkan.h>
#include <jni.h>
#include <dlfcn.h>
#include <cstdio>
#include <array>

namespace {
struct Loader {
    void* handle=dlopen("libvulkan.so",RTLD_LOCAL|RTLD_NOW);
    ~Loader() { if(handle) dlclose(handle); }
};
struct Instance {
    VkInstance value=VK_NULL_HANDLE;
    PFN_vkDestroyInstance destroy=nullptr;
    ~Instance() { if(value && destroy) destroy(value,nullptr); }
};
template<typename F> F resolve(PFN_vkGetInstanceProcAddr getter,VkInstance instance,const char* name) {
    return reinterpret_cast<F>(getter(instance,name));
}
}
extern "C" JNIEXPORT jstring JNICALL
Java_com_shamelessabyss_vesperwake_VulkanProbe_nativeInspect(JNIEnv* env,jobject) {
    Loader library;
    if(!library.handle) return env->NewStringUTF("unavailable: no Vulkan loader");
    auto get=reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(library.handle,"vkGetInstanceProcAddr"));
    if(!get) return env->NewStringUTF("unavailable: loader entry point missing");
    auto create=resolve<PFN_vkCreateInstance>(get,VK_NULL_HANDLE,"vkCreateInstance");
    auto getVersion=resolve<PFN_vkEnumerateInstanceVersion>(get,VK_NULL_HANDLE,"vkEnumerateInstanceVersion");
    Instance instance;
    instance.destroy=reinterpret_cast<PFN_vkDestroyInstance>(dlsym(library.handle,"vkDestroyInstance"));
    if(!create || !instance.destroy) return env->NewStringUTF("unavailable: instance lifecycle entry point missing");
    uint32_t runtime=VK_API_VERSION_1_0;
    if(getVersion && getVersion(&runtime)!=VK_SUCCESS) runtime=VK_API_VERSION_1_0;
    VkApplicationInfo ai{}; ai.sType=VK_STRUCTURE_TYPE_APPLICATION_INFO;
    ai.pApplicationName="Vesperwake capability probe"; ai.apiVersion=VK_API_VERSION_1_0;
    VkInstanceCreateInfo ci{}; ci.sType=VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO; ci.pApplicationInfo=&ai;
    VkInstance created=VK_NULL_HANDLE;
    if(create(&ci,nullptr,&created)!=VK_SUCCESS) return env->NewStringUTF("unavailable: Vulkan instance creation failed");
    instance.value=created;
    auto devicesCall=resolve<PFN_vkEnumeratePhysicalDevices>(get,instance.value,"vkEnumeratePhysicalDevices");
    auto props=resolve<PFN_vkGetPhysicalDeviceProperties>(get,instance.value,"vkGetPhysicalDeviceProperties");
    auto queues=resolve<PFN_vkGetPhysicalDeviceQueueFamilyProperties>(get,instance.value,"vkGetPhysicalDeviceQueueFamilyProperties");
    if(!devicesCall || !props || !queues) return env->NewStringUTF("unavailable: device query entry point missing");
    std::array<VkPhysicalDevice,16> devices{};
    uint32_t n=0;
    if(devicesCall(instance.value,&n,nullptr)!=VK_SUCCESS || n==0 || n>devices.size())
        return env->NewStringUTF("unavailable: device enumeration outside probe bounds");
    if(devicesCall(instance.value,&n,devices.data())!=VK_SUCCESS)
        return env->NewStringUTF("unavailable: Vulkan device list changed or failed");
    std::array<VkQueueFamilyProperties,64> families{};
    for(uint32_t d=0;d<n;++d) {
        uint32_t c=0; queues(devices[d],&c,nullptr);
        if(!c || c>families.size()) continue;
        queues(devices[d],&c,families.data());
        for(uint32_t i=0;i<c;++i) {
            if(!(families[i].queueFlags&VK_QUEUE_GRAPHICS_BIT) || !families[i].queueCount) continue;
            VkPhysicalDeviceProperties p{}; props(devices[d],&p);
            char out[340];
            std::snprintf(out,sizeof(out),
                "capability-only: Vulkan loader %u.%u.%u; device API %u.%u.%u; vendor 0x%04x; driver 0x%x; graphics family %u; max 2D texture %u.",
                VK_VERSION_MAJOR(runtime),VK_VERSION_MINOR(runtime),VK_VERSION_PATCH(runtime),
                VK_VERSION_MAJOR(p.apiVersion),VK_VERSION_MINOR(p.apiVersion),VK_VERSION_PATCH(p.apiVersion),
                p.vendorID,p.driverVersion,i,p.limits.maxImageDimension2D);
            return env->NewStringUTF(out);
        }
    }
    return env->NewStringUTF("unavailable: no graphics queue within probe bounds");
}
