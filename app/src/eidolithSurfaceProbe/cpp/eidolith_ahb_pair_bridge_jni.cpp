// SPDX-License-Identifier: Apache-2.0
#ifndef VK_USE_PLATFORM_ANDROID_KHR
#define VK_USE_PLATFORM_ANDROID_KHR 1
#endif
#include "eidolith_ahb_pair_bridge_gate.hpp"
#include "eidolith_ahb_pair_bridge_fixture.hpp"
#include "eidolith_ahb_pair_bridge_owner.hpp"
#include <android/hardware_buffer_jni.h>
#include <jni.h>
#include <dlfcn.h>
#include <memory>
#include <mutex>
#include <new>
#include <utility>

namespace eidolith::ahb::pair_bridge {
namespace {
using rect_worker::Worker;
using rect_worker::Producer;
constexpr Id artEpoch=1;
struct Session {
    std::thread::id thread=std::this_thread::get_id();
    std::unique_ptr<PinnedOwner> device;
    std::unique_ptr<Worker> worker; // destroy before device
    Identity identity;
    Gate gate;
    std::array<AHardwareBuffer*,2> backing;
    std::array<Producer,2> external{};
    Session(std::unique_ptr<PinnedOwner> d,std::unique_ptr<Worker> w,Identity i,
            std::array<AHardwareBuffer*,2> b)
      :device(std::move(d)),worker(std::move(w)),identity(i),gate(i),backing(b){}
    bool owns(jlong owner,jlong generation) const noexcept {
        return thread==std::this_thread::get_id()&&owner>0&&generation>0&&
            identity.owner==static_cast<Id>(owner)&&identity.generation==static_cast<Id>(generation);
    }
};
struct Registry {
    std::mutex mu;
    std::unique_ptr<Session> entry{};
    Id next=1;
    Id maxGeneration=0;
};
// Deliberate process-lifetime owner for at most one unresolved session; never destruct
// an uncertain worker during JNI unload and never allocate around that quarantine.
Registry* registry() noexcept {
    static Registry* const r=new(std::nothrow) Registry;
    return r;
}
constexpr jint code(Status s) noexcept {return static_cast<jint>(s);}
using GetBufferId=int (*)(const AHardwareBuffer*,std::uint64_t*);
GetBufferId idQuery() noexcept {
    // Newer Android API resolved only in this opt-in diagnostic; no API31
    // symbol in the minSdk26 shared object's import table.
    static const auto get=reinterpret_cast<GetBufferId>(dlsym(RTLD_DEFAULT,"AHardwareBuffer_getId"));
    return get;
}
Id id(AHardwareBuffer* b) noexcept {
    std::uint64_t exact=0;
    const auto get=idQuery();
    return b&&get&&get(b,&exact)==0 ? exact : 0;
}
jlong bits(Id i) noexcept {
    static_assert(sizeof(jlong)==sizeof(Id));
    jlong value{};std::memcpy(&value,&i,sizeof value);return value;
}
jobject result(JNIEnv* e,Status s,Identity i={},jobject first=nullptr,jobject second=nullptr) noexcept {
    if(e->ExceptionCheck()) return nullptr;
    auto c=e->FindClass("com/shamelessabyss/vesperwake/eidolith/EidolithNativeSurfaceProbeBridge$OpenResult");
    if(!c) return nullptr;
    const auto ctor=e->GetMethodID(c,"<init>","(IJJJJLandroid/hardware/HardwareBuffer;Landroid/hardware/HardwareBuffer;)V");
    auto obj=ctor?e->NewObject(c,ctor,code(s),bits(i.owner),bits(i.generation),bits(i.first),bits(i.second),first,second):nullptr;
    e->DeleteLocalRef(c);
    return obj;
}
jobject open(JNIEnv* e,jlong generation,jint w,jint h) {
    if(generation<=0||w!=static_cast<jint>(width)||h!=static_cast<jint>(height)) return result(e,Status::refused);
#if defined(VESPER_EIDOLITH_SURFACE_PAIR_PINNED) && VESPER_EIDOLITH_SURFACE_PAIR_PINNED
    if(!idQuery()) return result(e,Status::unusable);
    auto* r=registry();
    if(!r) return result(e,Status::unusable);
    std::lock_guard<std::mutex> lock(r->mu);
    if(r->entry) return result(e,Status::busy);
    if(static_cast<Id>(generation)<=r->maxGeneration||r->next>static_cast<Id>(INT64_MAX))
        return result(e,Status::stale);
    VkResult v=VK_ERROR_INITIALIZATION_FAILED;
    auto d=openPinnedOwner({width,height},v);
    if(!d || v!=VK_SUCCESS) return result(e,Status::unusable);
    // Heap storage avoids a half-megabyte fixed native stack frame.
    auto atlas=std::unique_ptr<std::array<std::uint32_t,atlas_crop::AtlasWords>>(
        new(std::nothrow) std::array<std::uint32_t,atlas_crop::AtlasWords>{});
    if(!atlas) return result(e,Status::unusable);
    fillBank(*atlas);
    auto worker=std::unique_ptr<Worker>(new(std::nothrow) Worker(d->context(),d->pipeline(),
        {width,height},static_cast<Id>(generation),artEpoch,true));
    if(!worker||worker->open(atlas->data(),atlas->size())!=VK_SUCCESS)
        return result(e,Status::unusable);
    std::array<AHardwareBuffer*,2> buffers{};
    for(unsigned k=0;k<2;++k) {
        const auto* s=worker->unopenedSlotForBridge(k);
        buffers[k]=s?s->reference:nullptr;
    }
    Identity i{r->next,static_cast<Id>(generation),id(buffers[0]),id(buffers[1])};
    if(!i.valid()||buffers[0]==buffers[1]) return result(e,Status::unusable);
    auto fresh=std::unique_ptr<Session>(new(std::nothrow) Session(std::move(d),std::move(worker),i,buffers));
    if(!fresh) return result(e,Status::unusable);
    auto a=AHardwareBuffer_toHardwareBuffer(e,buffers[0]); // transfer new managed reference
    auto b=a&&!e->ExceptionCheck()?AHardwareBuffer_toHardwareBuffer(e,buffers[1]):nullptr;
    auto answer=a&&b?result(e,Status::ready,i,a,b):result(e,Status::unusable);
    if(a) e->DeleteLocalRef(a);
    if(b) e->DeleteLocalRef(b);
    if(!a||!b||!answer||e->ExceptionCheck()) return answer;
    ++r->next; r->maxGeneration=i.generation;
    r->entry=std::move(fresh);
    return answer;
#else
    return result(e,Status::notWired);
#endif
}
Identity incoming(jlong o,jlong g,jlong a,jlong b) noexcept {
    return {o>0?static_cast<Id>(o):0,g>0?static_cast<Id>(g):0,static_cast<Id>(a),static_cast<Id>(b)};
}
}
}
using namespace eidolith::ahb::pair_bridge;
#define NATIVE(NAME) Java_com_shamelessabyss_vesperwake_eidolith_EidolithNativeSurfaceProbeBridge_##NAME
extern "C" JNIEXPORT jobject JNICALL NATIVE(nativeOpen)(JNIEnv* env,jclass,jlong g,jint w,jint h) {
    try { return open(env,g,w,h); } catch(...) { return result(env,Status::unusable); }
}
extern "C" JNIEXPORT jboolean JNICALL NATIVE(nativeVerifyOffer)(JNIEnv*,jclass,jlong o,jlong g,jlong a,jlong b) {
    auto* r=registry();if(!r) return JNI_FALSE;std::lock_guard<std::mutex> lock(r->mu);
    return r->entry&&r->entry->owns(o,g)&&r->entry->gate.offer(incoming(o,g,a,b))?JNI_TRUE:JNI_FALSE;
}
extern "C" JNIEXPORT jint JNICALL NATIVE(nativeAdopt)(JNIEnv*,jclass,jlong o,jlong g,jlong a,jlong b) {
    auto* r=registry();if(!r) return code(Status::unusable);std::lock_guard<std::mutex> lock(r->mu);
    return code(r->entry&&r->entry->owns(o,g)&&r->entry->gate.adopt(incoming(o,g,a,b))?Status::ready:Status::stale);
}
extern "C" JNIEXPORT jint JNICALL NATIVE(nativeDraw)(JNIEnv* env,jclass,jlong o,jlong g,jint selected,jobject buffer,
                                                       jbyteArray outRgba) {
    if(selected<0||selected>=2||!buffer||!outRgba||env->GetArrayLength(outRgba)!=static_cast<jsize>(rgbaBytes))
        return code(Status::refused);
    auto* r=registry();if(!r) return code(Status::unusable);std::lock_guard<std::mutex> lock(r->mu);
    auto* s=r->entry.get();if(!s||!s->owns(o,g)) return code(Status::stale);
    const auto f=static_cast<unsigned>(selected);
    // Borrowed ref; argument remains live by JNI; never retain or release its Java ref.
    auto* native=AHardwareBuffer_fromHardwareBuffer(env,buffer);
    const auto backingId=id(native);
    if(env->ExceptionCheck()||!backingId||!s->gate.draw(static_cast<Id>(o),static_cast<Id>(g),f,backingId)||
       native!=s->backing[f]) return code(Status::refused);
    if(s->gate.frame(f)==FrameState::unused) {
        if(!s->gate.start(f)) return code(Status::refused);
        const auto input=packet(f);
        const auto expected=oracle(f);
        const auto started=s->worker->submit(f,static_cast<Id>(g),artEpoch,f+1,input.data(),input.size(),
            {width,height},true,expected.data(),expected.size());
        if(started!=VK_SUCCESS) {s->gate.fail();return code(Status::unusable);}
    }
    const auto poll=s->worker->poll();
    if(poll==VK_NOT_READY) return code(Status::pending);
    if(poll!=VK_SUCCESS) {s->gate.fail();return code(Status::unusable);}
    const auto evidence=s->worker->measured(f);
    if(evidence.outcome==eidolith::ahb::rect_worker::PixelOutcome::mismatch) {
        s->gate.fail();return code(Status::mismatch);
    }
    const auto p=s->worker->completed(f);
    std::array<std::uint8_t,rgbaBytes> pixels{};
    if(p.slot!=f||!s->worker->copyCheckedPixels(p,pixels.data(),pixels.size())) {
        s->gate.fail();return code(Status::unusable);
    }
    env->SetByteArrayRegion(outRgba,0,static_cast<jsize>(pixels.size()),reinterpret_cast<const jbyte*>(pixels.data()));
    if(env->ExceptionCheck()) {s->gate.fail();return code(Status::unusable);}
    // A READY return authorizes the private managed adapter, not any external
    // caller, to submit this exact slot to Android; no presentation claim.
    const auto* published=s->worker->beginTrustedHandoff(p);
    if(!published) {s->gate.fail();return code(Status::unusable);}
    s->external[f]=p;
    if(published->reference!=s->backing[f]||id(published->reference)!=backingId||!s->gate.expose(f)) {
        s->gate.fail();return code(Status::unusable); // retain/quarantine ambiguous handoff
    }
    return code(Status::ready);
}
extern "C" JNIEXPORT jint JNICALL NATIVE(nativeAbortUnpublished)(JNIEnv*,jclass,jlong o,jlong g) {
    auto* r=registry();if(!r) return code(Status::unusable);std::lock_guard<std::mutex> lock(r->mu);
    auto* s=r->entry.get();if(!s||!s->owns(o,g)||!s->gate.unpublishedAbort(o,g)) return code(Status::stale);
    if(!s->worker->safeToRetire()) return code(Status::busy);
    r->entry.reset();return code(Status::ready);
}
extern "C" JNIEXPORT jint JNICALL NATIVE(nativeCloseAfterCompositorRetired)(JNIEnv*,jclass,jlong o,jlong g) {
    auto* r=registry();if(!r) return code(Status::unusable);std::lock_guard<std::mutex> lock(r->mu);
    auto* s=r->entry.get();if(!s||!s->owns(o,g)||!s->gate.closeOwner(o,g)) return code(Status::stale);
    // Trust boundary: private synchronously owner-thread adapter calls this only
    // after clear AND every exact compositor release fence, never commit/timeout.
    // No fd extraction, Boolean proof, public adoption, or generation guessing.
    for(unsigned f=0;f<2;++f) if(s->gate.frame(f)==FrameState::exposed) {
        const auto a=s->external[f];
        if(a.slot!=f||!s->worker->trustedRelease(a)||!s->gate.retireVerified(f,id(s->backing[f])))
            return code(Status::unusable);
    }
    if(!s->gate.nativeHoldsRetired()) return code(Status::busy);
    if(!s->worker->safeToRetire()) (void)s->worker->poll();
    if(!s->worker->safeToRetire()) return code(Status::busy);
    r->entry.reset();return code(Status::ready);
}
#undef NATIVE
