# SPDX-License-Identifier: Apache-2.0
"""Opt-in host pixel check requiring desktop ANGLE EGL/GLES3."""
import ctypes as c, os, sys, time, statistics
from pathlib import Path
ROOT=Path(__file__).resolve().parent.parent
dll=Path(sys.argv[1]).resolve()
directory=os.add_dll_directory(str(dll))
P=c.c_void_p; I=c.c_int; U=c.c_uint; F=c.c_float
E=c.CDLL(str(dll/"libEGL.dll")); G=c.CDLL(str(dll/"libGLESv2.dll"))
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
s=ep('eglCreatePbufferSurface',P,P,P,P)(d,conf,arr(0x3057,192,0x3056,128,0x3038))
x=ep('eglCreateContext',P,P,P,P,P)(d,conf,None,arr(0x3098,3,0x3038))
assert s and x and ep('eglMakeCurrent',U,P,P,P,P)(d,s,s,x)
label=gl('glGetString',c.c_char_p,U)(0x1f01).decode()
print(label)
if not label.startswith("ANGLE (") or "SwiftShader" in label or "Microsoft Basic Render" in label:
    raise RuntimeError("Hardware ANGLE required")
vertex=b"""#version 300 es
void main(){gl_Position=vec4(gl_VertexID==1?3.0:-1.0,gl_VertexID==2?3.0:-1.0,0.0,1.0);}
"""
fragment=(ROOT/"shaders/expedition.frag").read_bytes()
for name in ("../app/src/main/cpp/aurora_pixels.h","expedition.glsl"):
    fragment=fragment.replace(('#include "'+name+'"').encode(),(ROOT/"shaders"/name).read_bytes())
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
tex=U()
gl('glGenTextures',None,I,P)(1,c.byref(tex))
gl('glBindTexture',None,U,U)(0xde1,tex)
gl('glTexStorage2D',None,U,I,U,I,I)(0xde1,1,0x8236,512,468)
for k in (0x2800,0x2801): gl('glTexParameteri',None,U,U,I)(0xde1,k,0x2600)
gl('glDisable',None,U)(0x0bd0)

def dispatch(route):
    timings=[]
    for data,w,h,expected,save in route*20:
        gl('glViewport',None,I,I,I,I)(0,0,w,h)
        gl('glTexSubImage2D',None,U,I,I,I,I,I,U,U,P)(0xde1,0,0,0,512,468 if not timings else 1,0x8d94,0x1405,data)
        buf=(c.c_ubyte*(w*h*4))()
        start=time.perf_counter_ns()
        gl('glDrawArrays',None,U,I,I)(4,0,3)
        gl('glReadPixels',None,I,I,I,I,U,U,P)(0,0,w,h,0x1908,0x1401,buf)
        timings.append(time.perf_counter_ns()-start)
        assert gl('glGetError',U)()==0
        result=b''.join(bytes(buf[y*w*4:(y+1)*w*4]) for y in reversed(range(h)))
        if result!=expected:
            raise ValueError("ANGLE mismatch at byte %d"%next(i for i,b in enumerate(result) if b!=expected[i]))
        if len(timings)<=len(route):
            save(result)
    print(len(timings),"exact frames, draw through readback median ns",statistics.median(timings[1:]),
          "p95 ns",statistics.quantiles(timings[1:],n=100)[94])
