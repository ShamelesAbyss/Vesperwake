# SPDX-License-Identifier: Apache-2.0
"""Opt-in host pixel check using Mesa's EGL/GLES3; neither Android nor ANGLE."""
import ctypes as c, os
from pathlib import Path
ROOT=Path(__file__).resolve().parent.parent
os.environ["EGL_PLATFORM"]="surfaceless"
os.environ["MESA_SHADER_CACHE_DISABLE"]="true"
P=c.c_void_p; I=c.c_int; U=c.c_uint; F=c.c_float
E=c.CDLL("libEGL.so.1"); G=c.CDLL("libGLESv2.so.2")
def fn(lib,n,ret,*args):
    f=getattr(lib,n); f.restype=ret; f.argtypes=args; return f
def ep(n,ret,*args): return fn(E,n,ret,*args)
def gl(n,ret,*args): return fn(G,n,ret,*args)
def arr(*items): return (I*len(items))(*items)
d=ep('eglGetDisplay',P,P)(None)
assert ep('eglInitialize',U,P,P,P)(d,None,None)
assert ep('eglBindAPI',U,U)(0x30a0)
conf=P(); amount=I()
assert ep('eglChooseConfig',U,P,P,P,I,P)(d,arr(0x3033,1,0x3040,0x40,0x3024,8,0x3023,8,0x3022,8,0x3021,8,0x3038),c.byref(conf),1,c.byref(amount)) and amount.value==1
s=ep('eglCreatePbufferSurface',P,P,P,P)(d,conf,arr(0x3057,32,0x3056,24,0x3038))
x=ep('eglCreateContext',P,P,P,P,P)(d,conf,None,arr(0x3098,3,0x3038))
assert s and x and ep('eglMakeCurrent',U,P,P,P,P)(d,s,s,x)
label=gl('glGetString',c.c_char_p,U)(0x1f01).decode()
assert not label.startswith('ANGLE ('), label
vertex=(ROOT/"shaders/eidolith_angle_scene.vert").read_bytes()
fragment=(ROOT/"shaders/eidolith_angle_scene.frag").read_bytes()
pr=gl('glCreateProgram',U)()
for kind, src in ((0x8b31,vertex),(0x8b30,fragment)):
    sh=gl('glCreateShader',U,U)(kind); ptr=c.c_char_p(src)
    gl('glShaderSource',None,U,I,P,P)(sh,1,c.byref(ptr),None)
    gl('glCompileShader',None,U)(sh)
    ok=I(); gl('glGetShaderiv',None,U,U,P)(sh,0x8b81,c.byref(ok))
    if not ok.value:
        log=c.create_string_buffer(4096)
        gl('glGetShaderInfoLog',None,U,I,P,P)(sh,4096,None,log)
        raise AssertionError(log.value)
    gl('glAttachShader',None,U,U)(pr,sh)
gl('glLinkProgram',None,U)(pr)
ok=I(); gl('glGetProgramiv',None,U,U,P)(pr,0x8b82,c.byref(ok)); assert ok.value
gl('glUseProgram',None,U)(pr)
uniform=gl('glGetUniformLocation',I,U,c.c_char_p)
gl('glUniform2i',None,I,I,I)(uniform(pr,b'uSize'),32,24)
gl('glUniform1i',None,I,I)(uniform(pr,b'uAtlas'),0)
tex=U(); gl('glGenTextures',None,I,P)(1,c.byref(tex)); gl('glBindTexture',None,U,U)(0x0de1,tex)
gl('glTexStorage2D',None,U,I,U,I,I)(0xde1,1,0x8058,384,360)
pixels=(c.c_ubyte*(384*360*4))()
for j in range(24):
    for i in range(24):
        off=4*(j*384+i); pixels[off:off+4]=(i*9,j*9,60,255)
gl('glTexSubImage2D',None,U,I,I,I,I,I,U,U,P)(0xde1,0,0,0,384,360,0x1908,0x1401,pixels)
for k in (0x2800,0x2801): gl('glTexParameteri',None,U,U,I)(0xde1,k,0x2600)
v=U(); b=U(); gl('glGenVertexArrays',None,I,P)(1,c.byref(v)); gl('glBindVertexArray',None,U)(v)
gl('glGenBuffers',None,I,P)(1,c.byref(b)); gl('glBindBuffer',None,U,U)(0x8892,b)
instances=arr(-2,-1,8,8,0,0,0,0, 4,3,4,3,-2,13,27,41)
gl('glBufferData',None,U,c.c_ssize_t,P,U)(0x8892,c.sizeof(instances),instances,0x88e0)
for k in (0,1):
    gl('glVertexAttribIPointer',None,U,I,U,I,P)(k,4,0x1404,32,16*k)
    gl('glEnableVertexAttribArray',None,U)(k)
    gl('glVertexAttribDivisor',None,U,U)(k,1)
gl('glViewport',None,I,I,I,I)(0,0,32,24)
gl('glDisable',None,U)(0x0bd0)
gl('glClearColor',None,F,F,F,F)(0,0,0,1)
gl('glClear',None,U)(0x4000)
gl('glDrawArraysInstanced',None,U,I,I,I)(4,0,6,2)
buf=(c.c_ubyte*(32*24*4))()
gl('glReadPixels',None,I,I,I,I,U,U,P)(0,0,32,24,0x1908,0x1401,buf)
assert gl('glGetError',U)()==0
for y in range(24):
    for x0 in range(32):
        p=4*((23-y)*32+x0)
        actual=tuple(buf[p:p+4])
        if 4<=x0<8 and 3<=y<6: want=(13,27,41,255)
        elif x0<6 and y<7: want=(((2*(x0+2)+1)*24//16)*9,((2*(y+1)+1)*24//16)*9,60,255)
        else: want=(0,0,0,255)
        assert actual==want,(x0,y,actual,want)
assert ep('eglMakeCurrent',U,P,P,P,P)(d,None,None,None)
assert ep('eglDestroySurface',U,P,P)(d,s) and ep('eglDestroyContext',U,P,P)(d,x)
assert ep('eglTerminate',U,P)(d)
print('PASS: GLES3 instanced terrain and actor overlay, exact 768 pixels on '+label+'; not ANGLE or Android')
