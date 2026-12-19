// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <EGL/egl.h>
#include <GLES3/gl3.h>
#include <exception>
#include <thread>
#include "eidolith_ews1.hpp"
#include "eidolith_angle_status.hpp"

namespace eidolith::angle {
// Keep synchronized with shaders/eidolith_angle_scene.{vert,frag}.
inline constexpr char vertexSource[]=R"glsl(#version 300 es
precision highp float; precision highp int;
layout(location=0) in ivec4 box; layout(location=1) in ivec4 ink;
uniform ivec2 uSize;
flat out ivec4 fBox; flat out ivec4 fInk;
const vec2 pts[6]=vec2[6](vec2(0,0),vec2(1,0),vec2(0,1),vec2(0,1),vec2(1,0),vec2(1,1));
void main(){ vec2 q=vec2(box.xy)+vec2(box.zw)*pts[gl_VertexID]; vec2 ndc=q*2.0/vec2(uSize)-1.0; gl_Position=vec4(ndc.x,-ndc.y,0,1); fBox=box;fInk=ink; })glsl";
inline constexpr char fragmentSource[]=R"glsl(#version 300 es
precision highp float; precision highp int;
flat in ivec4 fBox; flat in ivec4 fInk;
uniform ivec2 uSize; uniform highp sampler2D uAtlas;
out vec4 color;
void main(){
  if(fInk.x==-2){ color=vec4(vec3(fInk.yzw)/255.0,1); return; }
  ivec2 p=ivec2(int(gl_FragCoord.x),uSize.y-1-int(gl_FragCoord.y))-fBox.xy;
  ivec2 sub=clamp(((p*2+1)*24)/(fBox.zw*2),ivec2(0),ivec2(23));
  color=texelFetch(uAtlas,ivec2(fInk.x%16,fInk.x/16)*24+sub,0);
})glsl";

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
           !rgba||bytes!=384u*360u*4u||eglGetCurrentContext()!=EGL_NO_CONTEXT) return fail(Status::InvalidRequest);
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
        size_=glGetUniformLocation(program_,"uSize"); sampler_=glGetUniformLocation(program_,"uAtlas");
        glGenVertexArrays(1,&vao_); glGenBuffers(1,&vbo_); glGenTextures(1,&atlas_);
        if(size_<0||sampler_<0) return failOpen(Status::Shader);
        if(!vao_||!vbo_||!atlas_) return failOpen(Status::Atlas);
        glBindTexture(GL_TEXTURE_2D,atlas_); glPixelStorei(GL_UNPACK_ALIGNMENT,1);
        glTexStorage2D(GL_TEXTURE_2D,1,GL_RGBA8,384,360);
        glTexSubImage2D(GL_TEXTURE_2D,0,0,0,384,360,GL_RGBA,GL_UNSIGNED_BYTE,rgba);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
        if(glGetError()!=GL_NO_ERROR)return failOpen(Status::Atlas);
        status_=Status::Opened;
        return true;
    }

    // wanted is independently admitted by caller, not extracted from packet.
    // True acknowledges this exact ticket's EGL swap only, not panel presentation.
    bool submit(std::uint64_t serial,ews::Revision wanted,
                const std::uint8_t* data,std::size_t bytes) noexcept {
        if(!onWorker()||!generation_||wanted.surface!=generation_||wanted.art!=art_||
           !serial||serial<=serial_||poisoned_)return fail(Status::StaleTicket);
        ews::Frame f{};
        if(!ews::decode(data,bytes,wanted,f)||f.width!=w_||f.height!=h_||!ews::compose(f)) return fail(Status::Packet);
        serial_=serial;
        if(eglGetCurrentDisplay()!=d_||eglGetCurrentContext()!=ctx_||
           eglGetCurrentSurface(EGL_DRAW)!=surf_) return rejectDraw(Status::EglCurrent);
        if(const auto extent=scope();extent!=Status::Opened) return rejectDraw(extent);
        if(!angleProof()) return rejectDraw(Status::Driver);
        if(glGetError()!=GL_NO_ERROR) return rejectDraw(Status::PreDrawError);
        if(!draw(f)) return rejectDraw(Status::Draw);
        if(!eglSwapBuffers(d_,surf_)) return rejectDraw(Status::Swap);
        status_=Status::Queued;
        return true;
    }

    bool close(std::uint64_t gen) noexcept {
        if(!onWorker()||!gen||gen!=generation_) return false;
        if(ctx_!=EGL_NO_CONTEXT&&eglGetCurrentContext()==ctx_) {
            if(atlas_)glDeleteTextures(1,&atlas_);
            if(vbo_)glDeleteBuffers(1,&vbo_);
            if(vao_)glDeleteVertexArrays(1,&vao_);
            if(program_)glDeleteProgram(program_);
            atlas_=vbo_=vao_=program_=0;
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
        d_=EGL_NO_DISPLAY; program_=atlas_=vbo_=vao_=0; size_=sampler_=-1;
        generation_=serial_=art_=0; poisoned_=false;
        return true;
    }
    std::uint64_t liveGeneration() const noexcept { return onWorker()?generation_:0; }
    Status status() const noexcept { return onWorker()?status_:Status::InvalidRequest; }

private:
    bool draw(const ews::Frame& f) const noexcept {
        glBindFramebuffer(GL_FRAMEBUFFER,0); glViewport(0,0,w_,h_);
        glDisable(GL_SCISSOR_TEST); glDisable(GL_DEPTH_TEST); glDisable(GL_STENCIL_TEST);
        glDisable(GL_CULL_FACE); glDisable(GL_DITHER); glColorMask(GL_TRUE,GL_TRUE,GL_TRUE,GL_TRUE);
        glClearColor(.05f,.04f,.10f,1.f); glClear(GL_COLOR_BUFFER_BIT);
        glEnable(GL_BLEND); glBlendEquation(GL_FUNC_ADD); glBlendFunc(GL_ONE,GL_ONE_MINUS_SRC_ALPHA);
        glUseProgram(program_); glUniform2i(size_,w_,h_); glUniform1i(sampler_,0);
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D,atlas_);
        glBindVertexArray(vao_); glBindBuffer(GL_ARRAY_BUFFER,vbo_);
        glBufferData(GL_ARRAY_BUFFER,GLsizeiptr(f.count*sizeof(ews::Item)),f.items.data(),GL_STREAM_DRAW);
        glVertexAttribIPointer(0,4,GL_INT,sizeof(ews::Item),nullptr);
        glVertexAttribIPointer(1,4,GL_INT,sizeof(ews::Item),reinterpret_cast<const void*>(offsetof(ews::Item,id)));
        glEnableVertexAttribArray(0); glEnableVertexAttribArray(1);
        glVertexAttribDivisor(0,1); glVertexAttribDivisor(1,1);
        glDrawArraysInstanced(GL_TRIANGLES,0,6,GLsizei(f.count));
        return glGetError()==GL_NO_ERROR;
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
    GLuint program_=0,vao_=0,vbo_=0,atlas_=0; GLint size_=-1,sampler_=-1;
};
}
