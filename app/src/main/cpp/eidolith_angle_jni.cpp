// SPDX-License-Identifier: Apache-2.0
#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <jni.h>
#include <array>
#include <cstring>
#include <memory>
#include <mutex>
#include <new>
#include "eidolith_angle_runtime.hpp"
#if defined(VESPER_EIDOLITH_EXPEDITION_ANGLE)
#include "eidolith_expedition_angle_runtime.hpp"
#endif

namespace {
using eidolith::angle::Status;
using eidolith::angle::code;
constexpr jint bad=code(Status::InvalidRequest), quarantined=code(Status::Quarantined);
// EGL_DEFAULT_DISPLAY may also be used by HWUI. Keep this process-lived lease;
// never eglTerminate a display shared with Android's own renderer.
EGLDisplay display=EGL_NO_DISPLAY;
std::mutex lock;
std::uint64_t highWater{};
thread_local JNIEnv* proofEnv=nullptr;
thread_local jclass proofClass=nullptr;
thread_local jmethodID proofMethod=nullptr;

struct ProofScope {
    ProofScope(JNIEnv* e,jclass c) {
        proofEnv=e; proofClass=c;
        proofMethod=e->GetStaticMethodID(c,"allowAngleDriver","(Ljava/lang/String;Ljava/lang/String;)Z");
        if(e->ExceptionCheck()) { e->ExceptionClear(); proofMethod=nullptr; }
    }
    ~ProofScope() { proofEnv=nullptr; proofClass=nullptr; proofMethod=nullptr; }
};
bool admitted(const char* r,const char* v) {
    if(!proofEnv||!proofMethod||::strnlen(r,513)>512||::strnlen(v,513)>512) return false;
    auto a=proofEnv->NewStringUTF(r);
    if(!a || proofEnv->ExceptionCheck()) {
        if(proofEnv->ExceptionCheck()) proofEnv->ExceptionClear();
        if(a) proofEnv->DeleteLocalRef(a);
        return false;
    }
    auto b=proofEnv->NewStringUTF(v);
    bool ok=b && !proofEnv->ExceptionCheck() &&
        proofEnv->CallStaticBooleanMethod(proofClass,proofMethod,a,b)==JNI_TRUE;
    if(proofEnv->ExceptionCheck()) { proofEnv->ExceptionClear(); ok=false; }
    if(b) proofEnv->DeleteLocalRef(b);
    proofEnv->DeleteLocalRef(a);
    return ok;
}
struct WindowRelease { void operator()(ANativeWindow* w) const noexcept { if(w)ANativeWindow_release(w); } };
struct Binding {
    explicit Binding(ANativeWindow* w): window(w), runtime(admitted)
#if defined(VESPER_EIDOLITH_EXPEDITION_ANGLE)
      , expedition(admitted)
#endif
    {}
    bool close(std::uint64_t g) noexcept {
#if defined(VESPER_EIDOLITH_EXPEDITION_ANGLE)
        if(expeditionMode) return expedition.close(g);
#endif
        return runtime.close(g);
    }
    std::unique_ptr<ANativeWindow,WindowRelease> window;
    eidolith::angle::Runtime runtime;
#if defined(VESPER_EIDOLITH_EXPEDITION_ANGLE)
    eidolith::angle::expedition_gl::Runtime expedition;
#endif
    bool expeditionMode=false;
    std::uint64_t generation{};
    std::thread::id worker=std::this_thread::get_id();
};
// Deliberate retention when the caller hasn't proved retirement; never destroy
// another worker's live EGL objects from a finalizer or different generation.
std::unique_ptr<Binding>* holder() {
    static auto* const p=new(std::nothrow) std::unique_ptr<Binding>;
    return p;
}
Status config(EGLConfig& winner,EGLint& format) {
    if(display==EGL_NO_DISPLAY) {
        auto d=eglGetDisplay(EGL_DEFAULT_DISPLAY);
        if(d==EGL_NO_DISPLAY||!eglInitialize(d,nullptr,nullptr)) return Status::Display;
        display=d;
    }
    constexpr EGLint es3Bit=0x0040; // EGL_OPENGL_ES3_BIT
    // Color-only renderer: no depth attachment or exact depth bits are used.
    // Visual ID zero restores the ANativeWindow base format, per Android NDK.
    const EGLint want[]={EGL_SURFACE_TYPE,EGL_WINDOW_BIT,EGL_RENDERABLE_TYPE,es3Bit,
        EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,EGL_NONE};
    std::array<EGLConfig,64> options{};
    EGLint count=0;
    if(!eglChooseConfig(display,want,options.data(),EGLint(options.size()),&count))return Status::Config;
    for(EGLint i=0;i<count&&i<EGLint(options.size());++i) {
        const auto c=options[std::size_t(i)];
        auto equals=[&](EGLint key,EGLint expected) {
            EGLint v=0; return eglGetConfigAttrib(display,c,key,&v)&&v==expected;
        };
        if(equals(EGL_RED_SIZE,8)&&equals(EGL_GREEN_SIZE,8)&&equals(EGL_BLUE_SIZE,8)&&
           equals(EGL_ALPHA_SIZE,8)&&
           eglGetConfigAttrib(display,c,EGL_NATIVE_VISUAL_ID,&format)&&format>=0) {
            winner=c; return Status::Opened;
        }
    }
    return Status::Config;
}
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithAngleNative_nativeOpen(
    JNIEnv* e,jclass cls,jobject surface,jlong generation,jlong art,jint w,jint h,
    jbyteArray atlas,jboolean directRetired) {
    constexpr jsize atlasSize=384*360*4;
    if(directRetired!=JNI_TRUE||!surface||generation<1||art<1||w<32||h<24||w>192||h>128||
       !atlas||e->GetArrayLength(atlas)!=atlasSize) return bad;
    auto bytes=std::unique_ptr<std::uint8_t[]>(new(std::nothrow) std::uint8_t[atlasSize]);
    if(!bytes) return code(Status::Memory);
    e->GetByteArrayRegion(atlas,0,atlasSize,reinterpret_cast<jbyte*>(bytes.get()));
    if(e->ExceptionCheck()) { e->ExceptionClear(); return bad; }
    std::lock_guard<std::mutex> guard(lock);
    auto* active=holder();
    if(!active||*active||std::uint64_t(generation)<=highWater)return bad;
    highWater=std::uint64_t(generation);
    ProofScope proof(e,cls);
    if(!proofMethod)return code(Status::PolicyBridge);
    EGLConfig rc{}; EGLint format=0;
    if(const auto configured=config(rc,format);configured!=Status::Opened)return code(configured);
    auto* wref=ANativeWindow_fromSurface(e,surface);
    if(!wref||e->ExceptionCheck()) {
        if(wref)ANativeWindow_release(wref);
        if(e->ExceptionCheck()) e->ExceptionClear();
        return code(Status::NativeWindow);
    }
    auto b=std::unique_ptr<Binding>(new(std::nothrow) Binding(wref));
    if(!b) { ANativeWindow_release(wref); return code(Status::Memory); }
    b->generation=std::uint64_t(generation);
    if(ANativeWindow_setBuffersGeometry(wref,w,h,format)!=0) return code(Status::Geometry);
    if(!b->runtime.open(display,rc,wref,b->generation,std::uint64_t(art),w,h,bytes.get(),atlasSize)) {
        const auto why=code(b->runtime.status());
        if(b->runtime.liveGeneration()) { *active=std::move(b); return -1000+why; }
        return why;
    }
    *active=std::move(b);
    return 0; // Opened and ANGLE policy passed; not presented.
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithAngleNative_nativeSubmit(
    JNIEnv* e,jclass cls,jlong serial,jlong surface,jlong world,jlong viewport,jlong frame,jlong art,jbyteArray packet) {
    if(serial<1||surface<1||world<1||viewport<1||frame<0||art<1||!packet) return bad;
    const auto n=e->GetArrayLength(packet);
    std::array<std::uint8_t,4472> bytes{};
    if(n<120||std::size_t(n)>bytes.size())return bad;
    e->GetByteArrayRegion(packet,0,n,reinterpret_cast<jbyte*>(bytes.data()));
    if(e->ExceptionCheck()) { e->ExceptionClear(); return bad; }
    std::lock_guard<std::mutex> guard(lock);
    auto* active=holder();
    if(!active||!*active||(**active).expeditionMode||(**active).worker!=std::this_thread::get_id()||
       (**active).generation!=std::uint64_t(surface))return bad;
    ProofScope proof(e,cls);
    if(!proofMethod)return code(Status::PolicyBridge);
    const eidolith::ews::Revision wanted{std::uint64_t(surface),std::uint64_t(world),
        std::uint64_t(viewport),std::uint64_t(frame),std::uint64_t(art)};
    auto& runtime=(**active).runtime;
    runtime.submit(std::uint64_t(serial),wanted,bytes.data(),std::size_t(n));
    return code(runtime.status());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithAngleNative_nativeClose(
    JNIEnv*,jclass,jlong generation) {
    if(generation<1)return bad;
    std::lock_guard<std::mutex> guard(lock);
    auto* a=holder();
    if(!a||!*a||(**a).worker!=std::this_thread::get_id()||
       (**a).generation!=std::uint64_t(generation))return bad;
    if(!(**a).close(std::uint64_t(generation)))return quarantined;
    a->reset(); // releases ANativeWindow ref after EGL retirement only
    return 0;
}

#if defined(VESPER_EIDOLITH_EXPEDITION_ANGLE)
extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithAngleNative_nativeOpenExpedition(
    JNIEnv* e,jclass cls,jobject surface,jlong generation,jlong art,jint w,jint h,
    jobject atlas,jboolean directRetired) {
    using namespace eidolith::angle::expedition_gl;
    if(directRetired!=JNI_TRUE||!surface||generation<1||art<1||w<32||h<24||w>192||h>128) return bad;
    if(!atlas||e->GetDirectBufferCapacity(atlas)!=jlong(staticBytes))return code(Status::AtlasFormat);
    const auto* bytes=static_cast<const std::uint8_t*>(e->GetDirectBufferAddress(atlas));
    if(!bytes)return code(Status::AtlasFormat);
    std::lock_guard<std::mutex> guard(lock);
    auto* active=holder();
    if(!active||*active||std::uint64_t(generation)<=highWater)return bad;
    highWater=std::uint64_t(generation);
    ProofScope proof(e,cls);
    if(!proofMethod)return code(Status::PolicyBridge);
    EGLConfig rc{}; EGLint format=0;
    if(const auto configured=config(rc,format);configured!=Status::Opened)return code(configured);
    auto* wref=ANativeWindow_fromSurface(e,surface);
    if(!wref||e->ExceptionCheck()) {
        if(wref)ANativeWindow_release(wref);
        if(e->ExceptionCheck())e->ExceptionClear();
        return code(Status::NativeWindow);
    }
    auto b=std::unique_ptr<Binding>(new(std::nothrow) Binding(wref));
    if(!b) { ANativeWindow_release(wref); return code(Status::Memory); }
    b->generation=std::uint64_t(generation);
    b->expeditionMode=true;
    if(ANativeWindow_setBuffersGeometry(wref,w,h,format)!=0)return code(Status::Geometry);
    if(!b->expedition.open(display,rc,wref,b->generation,std::uint64_t(art),w,h,bytes,staticBytes)) {
        const auto why=code(b->expedition.status());
        if(b->expedition.liveGeneration()) { *active=std::move(b); return -1000+why; }
        return why;
    }
    *active=std::move(b);
    return code(Status::Opened);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithAngleNative_nativeSubmitExpedition(
    JNIEnv* e,jclass cls,jlong serial,jlong surface,jlong world,jlong viewport,jlong frame,jlong art,
    jbyteArray packet,jbyteArray extra,jbyteArray proofRgba) {
    using namespace eidolith::angle::expedition_gl;
    if(serial<1||surface<1||world<1||viewport<1||frame<0||art<1||!packet||!extra||!proofRgba||
       e->IsSameObject(packet,proofRgba)||e->IsSameObject(extra,proofRgba))return bad;
    const auto n=e->GetArrayLength(packet),m=e->GetArrayLength(extra),k=e->GetArrayLength(proofRgba);
    std::array<std::uint8_t,4472> bytes{};
    std::array<std::uint8_t,companionBytes> companion{};
    if(n<120||std::size_t(n)>bytes.size()||std::size_t(m)!=companion.size())return code(Status::Companion);
    if(k<=0||std::size_t(k)>proofMaxBytes)return bad;
    auto output=std::unique_ptr<std::uint8_t[]>(new(std::nothrow) std::uint8_t[std::size_t(k)]);
    if(!output)return code(Status::Memory);
    e->GetByteArrayRegion(packet,0,n,reinterpret_cast<jbyte*>(bytes.data()));
    if(e->ExceptionCheck()) { e->ExceptionClear();return bad; }
    e->GetByteArrayRegion(extra,0,m,reinterpret_cast<jbyte*>(companion.data()));
    if(e->ExceptionCheck()) { e->ExceptionClear();return bad; }
    std::lock_guard<std::mutex> guard(lock);
    auto* active=holder();
    if(!active||!*active||!(**active).expeditionMode||(**active).worker!=std::this_thread::get_id()||
       (**active).generation!=std::uint64_t(surface))return bad;
    ProofScope proof(e,cls);
    if(!proofMethod)return code(Status::PolicyBridge);
    const eidolith::ews::Revision wanted{std::uint64_t(surface),std::uint64_t(world),std::uint64_t(viewport),
        std::uint64_t(frame),std::uint64_t(art)};
    auto& runtime=(**active).expedition;
    if(!runtime.submit(std::uint64_t(serial),wanted,bytes.data(),std::size_t(n),companion.data(),
                       companion.size(),output.get(),std::size_t(k)))return code(runtime.status());
    e->SetByteArrayRegion(proofRgba,0,k,reinterpret_cast<const jbyte*>(output.get()));
    if(e->ExceptionCheck()) { e->ExceptionClear(); return code(Status::Readback); }
    return code(Status::Queued);
}
#endif
