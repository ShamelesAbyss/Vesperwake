// SPDX-License-Identifier: Apache-2.0
// Lifecycle integration with scripted Vulkan/Android calls; not a driver test.
#include <atomic>
#include <cassert>
#include <cstdio>
#include <cstring>
#include <memory>
#include <optional>
#include <stdexcept>
#include <thread>
#include "../engine/eidolith-experiments/wsi_retirement.hpp"

#define JNIEXPORT
#define JNICALL
using jobject=void*;
using jclass=void*;
using jstring=const char*;
struct JNIEnv {
    bool ExceptionCheck() { return false; }
    const char* NewStringUTF(const char* string) { return string; }
};
static unsigned destruction=0, probes=0;
static bool unsupported=false, ambiguous=false, complete=false;
static VkFence hostFence(unsigned n) {
#if VK_USE_64_BIT_PTR_DEFINES
    return reinterpret_cast<VkFence>(static_cast<std::uintptr_t>(n));
#else
    return static_cast<VkFence>(n);
#endif
}
static VKAPI_ATTR VkResult VKAPI_CALL status(VkDevice,VkFence f) {
    ++probes;
    return f==hostFence(2) && !complete ? VK_NOT_READY : VK_SUCCESS;
}
// Resolve the exact production symbol used by FencedOneShotOwner against the
// host double; this verifies the owner class, not the actual rendering calls.
extern "C" VKAPI_ATTR VkResult VKAPI_CALL vkGetFenceStatus(VkDevice d,VkFence f) { return status(d,f); }
static void* ANativeWindow_fromSurface(JNIEnv*,jobject s) { return s; }
struct Preview {
    VkDevice device=reinterpret_cast<VkDevice>(1);
    VkFence rendered=hostFence(1),presentDone=hostFence(2);
    void* window{};
    bool explicitlyFenced=false, acquirePending=false, imageOwed=false, submitted=false,
         presentArmed=false, presentationAccounted=false, retirementProven=false;
    ~Preview() { assert(!submitted || retirementProven); ++destruction; }
};
std::unique_ptr<Preview> strataSession;
static const char* initialize(Preview&,void*) { return unsupported ? "Unsupported: WSI test device feature" : nullptr; }
static const char* submitFrame(Preview& p,void*) {
    p.presentArmed=true; p.submitted=true;
    p.imageOwed=ambiguous; p.presentationAccounted=!ambiguous;
    return ambiguous ? "Retry: present surface changed" : "Vulkan present queued";
}
static const char* sessionError(JNIEnv*,const std::exception&) { return "Unavailable: exception"; }
#include "../app/src/main/cpp/eidolith_wsi_retirement_lab.hpp"

int main() {
    JNIEnv env;
    void* surface=reinterpret_cast<void*>(1);
    FencedOneShotOwner a,b;
    unsupported=true;
    assert(std::strcmp(a.begin(&env,surface),"Unsupported: WSI test device feature")==0);
    assert(destruction==1 && !fencedOwnerClaimed && probes==0);
    unsupported=false;
    assert(std::strcmp(a.begin(&env,surface),"WSI fenced frame queued; retirement pending")==0);
    assert(fencedOwnerClaimed);
    assert(std::strcmp(b.begin(&env,surface),"Unavailable: fenced WSI generation occupied or quarantined")==0);
    assert(std::strcmp(a.pollClose(),"WSI fenced retirement pending")==0 && probes==2 && destruction==1);
    complete=true;
    assert(std::strcmp(a.pollClose(),"WSI fenced retirement proved")==0 && probes==3 && destruction==2);
    assert(!fencedOwnerClaimed);
    ambiguous=true;
    assert(std::strcmp(b.begin(&env,surface),"Retry: present surface changed")==0);
    assert(fencedOwnerClaimed && destruction==2 && probes==3);
    std::thread other([&] {
        JNIEnv worker;
        FencedOneShotOwner denied;
        assert(std::strcmp(denied.begin(&worker,surface),"Unavailable: fenced WSI generation occupied or quarantined")==0);
    });
    other.join();
    assert(fencedOwnerClaimed && destruction==2 && probes==3);
    std::puts("EIDOLITH_WSI_RETIREMENT_OWNER_PASS: unsupported, positive fences, and capped quarantine");
}
