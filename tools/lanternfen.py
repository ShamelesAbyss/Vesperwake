# SPDX-License-Identifier: Apache-2.0
"""Bake original Lanternfen pixel clusters. Run from repo root with Python 3 + Pillow."""
import gzip
import hashlib
import math
import random
from pathlib import Path
from PIL import Image, ImageDraw

rng = random.Random(8191)
rand = rng.randrange
page = Image.new('RGBA', (512,512))
sprites = []
x0 = y0 = 2
shelf = 0


def ink(rgb, a=255):
    return (rgb>>16, rgb>>8 & 255, rgb & 255, a)


def sprite(name, w, h, frames=1, ticks=0):
    global x0, y0, shelf
    if x0 + (w+4)*frames > 514:
        x0, y0, shelf = 2, y0+shelf+4, 0
    assert x0+(w+4)*frames <= 514 and y0+h<=510, (name,x0,y0)
    sprites.append(f"    {name}({x0},{y0},{w},{h},{frames},{ticks})")
    for i in range(frames):
        tile=Image.new('RGBA',(w,h))
        yield ImageDraw.Draw(tile), i
        # Two transparent gutter texels per side. All samplers use nearest.
        page.paste(tile,(x0,y0))
        x0+=w+4
    shelf=max(shelf,h)


def fir(d,x,y,h,color,edge):
    d.line((x,y,x,y-h),ink(color))
    for j in range(2,h*4//5,2):
        w=1+j//5
        for sign in [-1,1]:
            tip=x+sign*rand(max(1,w//2),w+1)
            d.polygon([(x,y-h+j-2),(tip,y-h+j+2),(x,y-h+j+1)],ink(color))
            if sign==1 and rand(3)==0:
                d.point((tip,y-h+j+1),ink(edge))


for d,_ in sprite('RANGE',504,94):
    # Cyclic triangular ridges with a sunlit eastern face and lavender haze.
    def tri(x,p):
        return abs(x%p-p//2)
    for x in range(504):
        y=12+tri(x+7,168)*2//5+tri(x,72)//2+tri(x,18)//2+rand(2)
        d.line((x,y,x,93),ink(0x806293))
        for k in range(1,31):
            if (x+7-k*2)%168>86 and tri(x-k,18)<6-k//7:
                d.point((x,y+k),ink(0xdf8b95 if k<7 else 0xa57493))
        d.point((x,y),ink(0xf9aa94 if (x+7)%168>84 else 0x9975a0))
        a=53+tri(x+23,126)//3+tri(x,28)//3+rand(3)
        d.line((x,a,x,93),ink(0x504578))
        if x%4==0:
            fir(d,x,a+4,rand(5,14),0x504578,0x786399)

for d,_ in sprite('WOOD',504,66):
    for layer,color in enumerate((0x3d386b,0x292851,0x161d40)):
        for x in range(-4,515,3):
            y=40+layer*10+int(5*math.cos(x*math.pi/84))
            d.line((x,y,x,66),ink(color),4)
            fir(d,x,y+2,rand(8,34+layer*4),color,0x665587)

for d,_ in sprite('MOON',108,108):
    for r in range(54,31,-1):
        d.ellipse((54-r,54-r,54+r,54+r),ink(0xffb477,(54-r)*5))
    d.ellipse((22,22,86,86),ink(0xffedbe))
    d.ellipse((24,24,84,84),ink(0xffcca0))
    for i in range(96):
        x,y=rand(26,82),rand(26,82)
        if (x-54)**2+(y-54)**2 < 25**2:
            w=rand(2,8)
            d.ellipse((x-w,y-w//2,x+w,y+w//2),ink(rng.choice([0xffddaa,0xffe7b7,0xe69b8c])))
    for y in (35,68,73):
        d.line((rand(1,29),y,rand(30,102),y),ink(0xa86991,150),2)

for d,i in sprite('SPAN',120,120,2):
    # Voussoirs follow the intrados. The collapsed half loses its crown and coping.
    for x in range(120):
        for y in range(120):
            dx=x-60
            r=math.hypot(dx,min(0,y-74))
            if r<44 or (i and x>24+int(y*.13)+rand(4) and x<106): continue
            if y<15 and ((x//13)%2==0 or y<6+rand(3)): continue
            c=0x292641
            if y<24:
                c=0x78607c if y%6 else 0x453751
                if (x+y//6*8)%17==0: c=0x3b304d
            elif y<74 and r<56:
                c=0x9a7481 if dx>0 else 0x645271
                if int(math.atan2(y-74,dx)*30)%6==0: c=0x332c50
            elif y>=74 or r>=56:
                c=(0x493e61,0x554866,0x675474)[(x//9+y//6)%3]
                if y%6==0 or (x+5*(y//6))%11==0: c=0x322c4f
            if r<48: c=0x242340
            if 48<=r<49 or y in (15,21,71,76): c=0xd79579
            if x<3 or x>116: c=0x302b50
            d.point((x,y),ink(c))
    for start,end in ([(0,24),(110,120)] if i else [(0,120)]):
        for x in range(start,end):
            d.line((x,13-rand(5),x,15+rand(4)),ink(rng.choice([0x276063,0x29434e,0x527562])))
            if rand(6)==0:
                length=rand(6,36)
                for h in range(length):
                    a=x+int(2*math.sin(h/8))
                    d.point((a,h+15),ink(0x372a5a))
                    if h>3 and rand(4):
                        d.line((a-1,h+15,a+1,h+15),ink(rng.choice([0x8a54ad,0xc378cc,0xf2b5d6])))
            if rand(4)==0: d.point((x,12),ink(0xffcf85))

for d,_ in sprite('CYPRESS',96,126):
    d.polygon([(28,126),(39,51),(54,19),(48,59),(47,113),(66,126)],ink(0x14142e))
    for x,y in [(36,23),(45,16),(66,30),(20,47),(79,56),(44,45)]:
        d.line((42,88,x,y),ink(0x13162d),5)
        for i in range(85):
            a,b=x+rand(-18,19),y+rand(-11,12)
            d.ellipse((a-6,b-3,a+6,b+4),ink(rng.choice([0x141933,0x1b2241,0x16243a,0x20324a])))
            if i%6==0:
                d.line((a,b,a-3,b+rand(10,37)),ink(0x253551))
            if i%3==0: d.line((a,b,a+3,b-1),ink(0x33505b))
    for y in range(68,125):
        d.point((47,y),ink(0x975876))

for d,i in sprite('FALL',24,72,6,4):
    for x in range(24):
        c=[0x155074,0x18728a,0x239fa9,0x65e8da,0xb2fff1][(x*13+x//4)%5]
        for y in range(72):
            t=(y+72-i*12+7*x)%36
            col=0xf1ffdc if y<2 or t<3 else c
            d.point((x,y),ink(col,135 if x in (0,23) else 235))
        d.point((x,69-rand(4)),ink(0xedfff8))
    for j in range(16):
        x,y=rand(24),rand(68,72)
        d.line((x-2,y,x+2,y),ink(0xaffffc))

for d,i in sprite('BASIN',84,18,4,6):
    for y in range(18):
        d.line((0,y,83,y),ink(0x1b4567 if y<9 else 0x22294a))
        for x in range(0,84,3):
            a=x+int(3*math.sin(i*1.57+y))
            if abs(a-42)<15 or a%36<6:
                d.line((x,y,x+rand(1,6),y),ink(rng.choice([0x329eb0,0x6cdbd4,0x468299,0x317587])))
    d.ellipse((24,2,60,5),outline=ink(0xaaffec))
    d.line((32,0,51,0),ink(0xfffdd7),2)

for d,i in sprite('REED',24,24,6):
    for j in range(8):
        x=rand(6,19)
        end=x+rand(-6,6)
        y=rand(7,22)
        d.line((x,23,end,y),ink(0x305762),2)
        d.line((x,22,end,y),ink(0x69a884))
        if j%3==0: d.line((end,y,end,y-2),ink(0xb6df86))
    if i<3:
        d.line((11,23,10+i,4),ink(0xe0b77a))
        d.ellipse((8+i,1,12+i,7),ink(0xdf774d))
        d.line((10+i,2,10+i,5),ink(0xfff7a0),2)

for d,i in sprite('SKIPPER',30,22,4,8):
    lift=[0,1,2,0][i]
    d.line((7,16,3,13,1,14),ink(0xa9c663),2)
    for x,k in ((8,lift),(20,2-lift)):
        d.line((x,16,x-k,20,x+3-k,20),ink(0xffb55c),2)
    d.ellipse((4,10-lift,24,18),ink(0x15324a))
    d.ellipse((5,10-lift,23,16),ink(0x429581))
    d.ellipse((14,8-lift,26,17-lift),ink(0x73d495))
    d.line((12,16,23,16-lift),ink(0xeed98a),2)
    d.rectangle((21,10-lift,23,13-lift),ink(0x161632))
    d.point((22,10-lift),ink(0xfff1b3))
    d.line((16,11-lift,11,6-lift),ink(0xa3d678),2)
    d.polygon([(13,7-lift),(5,7),(3,3),(10,3)],ink(0xb7d66e))
    d.line((5,4,10,5),ink(0xf5d66b))

for d,i in sprite('GLASS',38,32,4):
    for x in [7,14,22,29]:
        d.line((x,23,x-3,29,x+1,31),ink(0xe19e72),2)
    d.ellipse((3,15,34,27),ink(0x301f3f))
    for x in range(6,30,5):
        y=12-i*3+abs(x-18)//3
        d.polygon([(x,22),(x-3,y),(x+4,y+5),(x+6,22)],ink(0x56679e if i==0 else 0xbf4766))
        d.line((x-3,y,x+2,20),ink(0x9dede6 if i==0 else 0xffbf73),2)
    d.line((26,22,35,20),ink(0xf9b161),2)
    d.point((30,21),ink(0xffffd0))

for d,i in sprite('PICK',24,24,6):
    tip=[(13,4),(18,6),(21,13)][i%3]
    d.line((5,20,*tip),ink(0x422938),3)
    d.line((5,20,*tip),ink(0xe29c58))
    x,y=tip
    for t in range(-6,7):
        a=math.atan2(x-5,20-y)
        u,v=t,t*t//10
        xx=x+round(u*math.cos(a)-v*math.sin(a))
        yy=y+round(u*math.sin(a)+v*math.cos(a))
        d.rectangle((xx-1,yy-1,xx+1,yy+1),ink(0x5bb59a if i>=3 else 0x866b70))
        d.point((xx,yy-1),ink(0xacfdd4 if i>=3 else 0xffdfac))

for d,i in sprite('ROOTS',24,24,5):
    for x in range(2,23,5):
        for y in range(rand(4,22)):
            a=x+round(math.sin(y*.45+x)*1.6)
            d.line((a,y,a+1,y),ink(0x794157))
            d.point((a+1,y),ink(0xaa6859))

for d,i in sprite('MOTH',24,18,4,3):
    for sign in [-1,1]:
        w=[9,6,3,7][i]
        d.polygon([(12,10),(12+sign*w,2),(12+sign*w,12),(12+sign*4,14)],ink(0xc48fdf))
        d.line((12,10,12+sign*w,3),ink(0xffd4e3),2)
    d.line((12,7,12,14),ink(0xfff1ac),2)

for d,_ in sprite('SPOUT',36,13):
    d.polygon([(0,0),(36,0),(36,9),(29,9),(24,13),(7,11),(0,7)],ink(0x282241))
    for x in range(1,36,6):
        d.rectangle((x,1,x+4,6),ink(0x645678))
        d.line((x,1,x+3,1),ink(0xc68c83))
    d.line((4,4,35,4),ink(0x38869c),2)
    d.line((6,6,29,6),ink(0x79eee2),2)

for d,i in sprite('SHOAL',30,8,3):
    d.ellipse((1,1,29,7),ink(0x192741,196))
    for j in range(6):
        x=rand(4,20)
        d.line((x,rand(2,6),x+rand(3,9),5),ink(0x6a9aa8,145))
    d.line((5+i,3,10+i,3),ink(0xe5bba7))

for d,i in sprite('MIST',40,18,6,4):
    for j in range(14):
        t=(j*5+i)%6
        x=20+(-1 if j%2 else 1)*(j%7+2*t)
        y=int(15-1.2*t*(6-t)*(1+j%3*.2))
        d.line((x,y,x+1,y),ink(0xafffff,234-25*t))

raw=page.tobytes()
Path("app/src/main/assets/prisma/lanternfen.rgba.gz").write_bytes(gzip.compress(raw,mtime=0))
meta="""// SPDX-License-Identifier: Apache-2.0
// Generated by tools/lanternfen.py. Coordinates exclude the transparent gutters.
package com.shamelessabyss.vesperwake

internal enum class FenArt(val x:Int,val y:Int,val w:Int,val h:Int,val frames:Int,val ticks:Int) {
""" + ",\n".join(sprites) + "\n}\n"
Path("app/src/main/java/com/shamelessabyss/vesperwake/FenArt.kt").write_text(meta,encoding="utf8",newline="\n")
print(hashlib.sha256(raw).hexdigest(),y0+shelf)
