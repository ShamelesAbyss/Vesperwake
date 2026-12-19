// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <EGL/egl.h>
#include <GLES3/gl3.h>
#include <array>
#include <exception>
#include <memory>
#include <new>
#include <thread>
#include "eidolith_ews1.hpp"
#include "eidolith_angle_status.hpp"
#include "expedition.hpp"
#include "eidolith_expedition_gles_source.hpp"

namespace eidolith::angle::expedition_gl {
// Shared original RGBA8 assets including their gutters; only the 512-word
// dynamic row is private to this backend. Input contains canonical tail padding.
inline constexpr std::size_t staticBytes=512u*(expedition::rows-1)*4u;
inline constexpr std::size_t rgbaBytes=(448u*420u+324u*156u)*4u;
inline constexpr std::size_t companionBytes=1812;
inline constexpr std::size_t proofMaxBytes=192u*128u*4u;
static_assert(rgbaBytes==954816 && staticBytes==956416 && rgbaBytes<=staticBytes);
inline constexpr char vertexSource[]=R"glsl(#version 300 es
void main(){gl_Position=vec4(gl_VertexID==1?3.0:-1.0,gl_VertexID==2?3.0:-1.0,0.0,1.0);}
)glsl";

class Runtime final {
public:
    using Proof=bool(*)(const char* renderer,const char* version);
    explicit Runtime(Proof policy) noexcept : proof_(policy), worker_(std::this_thread::get_id()) {}
    ~Runtime() { if(!onWorker()||generation_) std::terminate(); }
    Runtime(const Runtime&)=delete;
    Runtime& operator=(const Runtime&)=delete;

    // Display/config/window lease belongs to caller and must survive successful close.
    bool open(EGLDisplay d,EGLConfig config,EGLNativeWindowType window,std::uint64_t gen,
              std::uint64_t art,int w,int h,const std::uint8_t* rgba,std::size_t bytes) noexcept {
        if(!onWorker()||generation_||gen<=highWater_||!art||((gen|art)>>63)!=0||
           !proof_||d==EGL_NO_DISPLAY||!config||!window||w<32||w>192||h<24||h>128||
           eglGetCurrentContext()!=EGL_NO_CONTEXT) return fail(Status::InvalidRequest);
        if(!rgba||bytes!=staticBytes) return fail(Status::AtlasFormat);
        for(std::size_t i=rgbaBytes;i<bytes;++i) if(rgba[i]) return fail(Status::AtlasFormat);
        auto words=std::unique_ptr<std::uint32_t[]>(new(std::nothrow) std::uint32_t[512u*(expedition::rows-1)]);
        if(!words) return fail(Status::Memory);
        // Explicit LE word interpretation, no alpha or color conversion.
        for(std::size_t i=0;i<bytes/4;++i) words[i]=ews::u32(rgba+i*4);
        highWater_=generation_=gen; art_=art; d_=d; w_=w; h_=h;
        if(!eglBindAPI(EGL_OPENGL_ES_API)) return failOpen(Status::EglApi);
        const EGLint attrs[]={EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE};
        ctx_=eglCreateContext(d_,config,EGL_NO_CONTEXT,attrs);
        if(ctx_==EGL_NO_CONTEXT) return failOpen(Status::EglContext);
        surf_=eglCreateWindowSurface(d_,config,window,nullptr);
        if(surf_==EGL_NO_SURFACE) return failOpen(Status::EglSurface);
        if(!eglMakeCurrent(d_,surf_,surf_,ctx_)) return failOpen(Status::EglCurrent);
        if(const auto extent=scope();extent!=Status::Opened) return failOpen(extent);
        if(!angleProof()) return failOpen(Status::Driver);
        GLint major=0; glGetIntegerv(GL_MAJOR_VERSION,&major);
        if(major<3||glGetError()!=GL_NO_ERROR) return failOpen(Status::Es3);
        program_=link();
        if(!program_)return failOpen(Status::Shader);
        sampler_=glGetUniformLocation(program_,"scene");
        glGenVertexArrays(1,&vao_); glGenTextures(1,&atlas_);
        if(sampler_<0) return failOpen(Status::Shader);
        if(!vao_||!atlas_) return failOpen(Status::Atlas);
        glBindTexture(GL_TEXTURE_2D,atlas_); glPixelStorei(GL_UNPACK_ALIGNMENT,4);
        glTexStorage2D(GL_TEXTURE_2D,1,GL_R32UI,512,expedition::rows);
        glTexSubImage2D(GL_TEXTURE_2D,0,0,1,512,expedition::rows-1,GL_RED_INTEGER,GL_UNSIGNED_INT,words.get());
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
        if(glGetError()!=GL_NO_ERROR)return failOpen(Status::Atlas);
        status_=Status::Opened;
        return true;
    }

    // wanted is independently admitted by caller, not extracted from packet.
    // True acknowledges this exact ticket's EGL swap only, not panel presentation.
    bool submit(std::uint64_t serial,ews::Revision wanted,
                const std::uint8_t* data,std::size_t bytes,const std::uint8_t* companion,
                std::size_t extra,std::uint8_t* proof,std::size_t proofBytes) noexcept {
        if(!onWorker()||!generation_||wanted.surface!=generation_||wanted.art!=art_||
           !serial||serial<=serial_||poisoned_)return fail(Status::StaleTicket);
        if(!proof||proofBytes!=std::size_t(w_)*h_*4) return fail(Status::InvalidRequest);
        expedition::Row row{};
        if(extra!=companionBytes||!expedition::prepare(data,bytes,wanted,companion,extra,row)||
           row[14]!=std::uint32_t(w_)||row[15]!=std::uint32_t(h_)) return fail(Status::Companion);
        serial_=serial;
        if(eglGetCurrentDisplay()!=d_||eglGetCurrentContext()!=ctx_||
           eglGetCurrentSurface(EGL_DRAW)!=surf_) return rejectDraw(Status::EglCurrent);
        if(const auto extent=scope();extent!=Status::Opened) return rejectDraw(extent);
        if(!angleProof()) return rejectDraw(Status::Driver);
        if(glGetError()!=GL_NO_ERROR) return rejectDraw(Status::PreDrawError);
        if(!draw(row)) return rejectDraw(Status::Draw);
        if(!readback(proof)) return rejectDraw(Status::Readback);
        if(!eglSwapBuffers(d_,surf_)) return rejectDraw(Status::Swap);
        status_=Status::Queued;
        return true;
    }

    bool close(std::uint64_t gen) noexcept {
        if(!onWorker()||!gen||gen!=generation_) return false;
        if(ctx_!=EGL_NO_CONTEXT&&eglGetCurrentContext()==ctx_) {
            if(atlas_)glDeleteTextures(1,&atlas_);
            if(vao_)glDeleteVertexArrays(1,&vao_);
            if(program_)glDeleteProgram(program_);
            atlas_=vao_=program_=0;
            if(!eglMakeCurrent(d_,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT)) {
                poisoned_=true; return false;
            }
        }
        if(surf_!=EGL_NO_SURFACE) {
            if(!eglDestroySurface(d_,surf_)) { poisoned_=true; return false; }
            surf_=EGL_NO_SURFACE;
        }
        if(ctx_!=EGL_NO_CONTEXT) {
            if(!eglDestroyContext(d_,ctx_)) { poisoned_=true; return false; }
            ctx_=EGL_NO_CONTEXT;
        }
        d_=EGL_NO_DISPLAY; program_=atlas_=vao_=0; sampler_=-1;
        generation_=serial_=art_=0; poisoned_=false;
        return true;
    }
    std::uint64_t liveGeneration() const noexcept { return onWorker()?generation_:0; }
    Status status() const noexcept { return onWorker()?status_:Status::InvalidRequest; }

private:
    bool draw(const expedition::Row& row) const noexcept {
        glBindFramebuffer(GL_FRAMEBUFFER,0); glViewport(0,0,w_,h_);
        glDisable(GL_SCISSOR_TEST); glDisable(GL_DEPTH_TEST); glDisable(GL_STENCIL_TEST);
        glDisable(GL_CULL_FACE); glDisable(GL_DITHER); glDisable(GL_BLEND);
        glColorMask(GL_TRUE,GL_TRUE,GL_TRUE,GL_TRUE);
        glUseProgram(program_); glUniform1i(sampler_,0);
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D,atlas_);
        glTexSubImage2D(GL_TEXTURE_2D,0,0,0,512,1,GL_RED_INTEGER,GL_UNSIGNED_INT,row.data());
        glBindVertexArray(vao_);
        glDrawArrays(GL_TRIANGLES,0,3);
        return glGetError()==GL_NO_ERROR;
    }
    bool readback(std::uint8_t* output) const noexcept {
        glPixelStorei(GL_PACK_ALIGNMENT,4);
        glReadPixels(0,0,w_,h_,GL_RGBA,GL_UNSIGNED_BYTE,output);
        if(glGetError()!=GL_NO_ERROR) return false;
        const auto stride=std::size_t(w_)*4;
        for(int y=0;y<h_/2;++y) {
            auto* a=output+std::size_t(y)*stride;
            auto* b=output+std::size_t(h_-1-y)*stride;
            for(std::size_t x=0;x<stride;++x) {
                const auto saved=a[x]; a[x]=b[x]; b[x]=saved;
            }
        }
        return true;
    }
    bool onWorker() const noexcept { return std::this_thread::get_id()==worker_; }
    bool angleProof() const noexcept {
        auto r=reinterpret_cast<const char*>(glGetString(GL_RENDERER));
        auto v=reinterpret_cast<const char*>(glGetString(GL_VERSION));
        return r&&v&&proof_(r,v);
    }
    Status scope() const noexcept {
        EGLint w=0,h=0;
        if(!eglQuerySurface(d_,surf_,EGL_WIDTH,&w)||!eglQuerySurface(d_,surf_,EGL_HEIGHT,&h))
            return Status::ExtentQuery;
        return w==w_&&h==h_?Status::Opened:Status::ExtentMismatch;
    }
    bool fail(Status s) noexcept { if(onWorker())status_=s; return false; }
    bool rejectDraw(Status s) noexcept { poisoned_=true; return fail(s); }
    bool failOpen(Status s) noexcept { close(generation_); return fail(s); }
    static GLuint shader(GLenum kind,const char* source) noexcept {
        const auto o=glCreateShader(kind);
        if(!o)return 0;
        glShaderSource(o,1,&source,nullptr); glCompileShader(o);
        GLint ok=0; glGetShaderiv(o,GL_COMPILE_STATUS,&ok);
        if(ok)return o;
        glDeleteShader(o); return 0;
    }
    static GLuint link() noexcept {
        const auto v=shader(GL_VERTEX_SHADER,vertexSource),f=shader(GL_FRAGMENT_SHADER,fragmentSource);
        GLuint p=0;
        if(v&&f) {
            p=glCreateProgram();
            if(p) {
                glAttachShader(p,v); glAttachShader(p,f); glLinkProgram(p);
                GLint ok=0; glGetProgramiv(p,GL_LINK_STATUS,&ok);
                if(!ok) { glDeleteProgram(p); p=0; }
            }
        }
        if(v)glDeleteShader(v);
        if(f)glDeleteShader(f);
        return p;
    }
    Proof proof_; std::thread::id worker_;
    std::uint64_t generation_=0,highWater_=0,art_=0,serial_=0;
    Status status_=Status::Blocked;
    bool poisoned_=false; int w_=0,h_=0;
    EGLDisplay d_=EGL_NO_DISPLAY; EGLContext ctx_=EGL_NO_CONTEXT; EGLSurface surf_=EGL_NO_SURFACE;
    GLuint program_=0,vao_=0,atlas_=0; GLint sampler_=-1;
};
}
