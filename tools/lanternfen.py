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

# Catkin adapts the crown lighting and bent reeds from codex/lantern-bloom
# (32283d27). Keep both plants on private streams. The original WILLOW is
# also a live Sporelight cut, and BOLE carries Buttonwood's fluted grain.
def leaf_pad(d, r, x, y, rx, ry, palette):
    """Overlapping sprays on an ellipsoid lit from upper left."""
    d.ellipse((x-rx+1,y-ry+1,x+rx-1,y+ry-1),ink(palette[0]))
    count = round(1.1*rx*ry)
    for j in range(count):
        a = j*2.39996323
        radius = math.sqrt((j+.5)/count)
        nx, ny = math.cos(a)*radius, math.sin(a)*radius
        nz = math.sqrt(1-radius*radius)
        light = -.48*nx - .78*ny + .38*nz + r.uniform(-.22,.22)
        k = max(0,min(len(palette)-2, int((light+.32)*3)))
        u, v = round(x+rx*nx), round(y+ry*ny-.13*rx*nx)
        w = r.randint(1,3)
        d.line((u-w,v,u+w,v),ink(palette[k]))
        d.line((u-w+1,v-1,u,v-1),ink(palette[k+1]))
        d.line((u,v+1,u+w-1,v+1),ink(palette[max(0,k-1)]))


def lantern_cypress(d):
    r = random.Random(721)
    shade = (0x141932,0x212447,0x293858,0x2b5067,0x397079,0x69a798)
    light = (0x1c253f,0x273e56,0x28606b,0x428783,0x7bb696,0xc5dda1)
    bark = (0x17152e,0x2d203b,0x4e2a45,0x743c51,0xa15c53,0xd98d5c)
    pads = [(63,27,18,12),(25,37,16,12),(49,15,17,11),
            (74,46,16,12),(19,55,14,9),(43,42,20,13),(57,61,15,8)]
    catkins = ((10,77),(16,84),(28,74),(39,68),(53,89),(62,82),(78,75),(84,70))
    for x,y in catkins:
        d.ellipse((x-3,y-3,x+3,y+3),ink(0xf98842,58))
    for x,y,_,_ in pads:
        # Heavy lower forks sweep out from the trunk, then turn upwards.
        for b in range(92,y-1,-1):
            u = (92-b)/(92-y)
            a = round(44+(x-44)*math.sin(u*math.pi*.5))
            span = round(3.5-2*u)
            d.line((a-span,b,a+span,b),ink(bark[0]))
            d.line((a-span+1,b,a,b),ink(bark[2]))
            d.point((a-span+1,b),ink(bark[4]))
    # Fluted heartwood opens into a skirt of submerged roots. The ribs
    # split around the knot and turn with the axis of the tree.
    for y in range(46,126):
        t = (y-46)/79
        x = 46+round(3.4*math.sin(t*6.2))
        radius = 3+round(t*4+12*t**12)
        for dx in range(-radius,radius+1):
            u = dx/radius
            rib = math.sin(13*u+t*6-2*math.exp(-((y-99)/5)**2))
            side = math.sqrt(max(0,1-u*u))
            sun = .58*side-.63*u+.25*rib
            band = 0 if abs(dx)==radius else min(5,max(0,round(1+3*sun)))
            d.point((x+dx,y),ink(bark[band]))
    d.ellipse((40,95,45,102),ink(bark[0]),outline=ink(bark[2]))
    d.arc((40,95,45,102),55,194,ink(bark[5]))
    d.line((42,99,43,97),ink(bark[3]))
    for end,heel in [(22,40),(67,47),(34,43),(55,45)]:
        root = [(heel,108),(heel+(end-heel)//5,118),(end,125)]
        d.line(root,ink(bark[0]),4)
        d.line(root,ink(bark[3]),2)
        d.line((root[1],end,124),ink(bark[4]))
    for x,y in catkins:
        d.line((x+2,y-28,x,y-13,x+1,y-7,x,y),ink(0x254456))
        d.line((x+2,y-10,x+1,y-9),ink(0x69a798))
        d.line((x-1,y-7,x+1,y-5),ink(0x428783))
    for j,(x,y,rx,ry) in enumerate(pads):
        for a in range(x-rx+3,x+rx-1,3):
            length = r.randrange(5,25)
            end = y+ry+length
            tip = a+r.randint(-2,2)
            d.line((a,y,a,y+ry,tip,end),ink(shade[r.randrange(1,4)]))
            for h in range(0,length,3):
                b = a+round((tip-a)*h/length)
                d.line((b,y+ry+h,b+r.choice((-1,1)),y+ry+h-1),ink(shade[r.randrange(2,5)]))
            if r.random()<.25:
                d.point((tip,end),ink(light[-2]))
        leaf_pad(d,r,x,y,rx,ry,light if j in (1,2,4,5) else shade)
    # Catch the light below the fringe. Keep a bright core even at the
    # smallest size of the cypress on the banks.
    for x,y in catkins:
        d.line((x-1,y-2,x-1,y+1),ink(0xc95b41))
        d.line((x,y-3,x,y+2),ink(0xffbe60))
        d.line((x+1,y-1,x+1,y+1),ink(0xef8b47))
        d.line((x,y-1,x,y),ink(0xfff9b4))


def reed_clump(d, frame):
    # Flower frames share their roots and lengths. Bend the tips through
    # a quadratic arc so that a gust never slides the plant off the bank.
    flowering = frame<3
    r = random.Random(410 if flowering else 511+frame)
    lean = frame%3-1
    for j in range(15):
        a = j*2.39996323
        x = 11+round(math.cos(a)*math.sqrt((j+.5)/15)*8)
        h = r.randint(7,18) - abs(x-11)//2
        bend = (x-11)*.62 + lean*2 + r.uniform(-2,2)
        prev = x
        for y in range(h):
            t = y/h
            px = min(22,max(0,round(x+bend*t*t)))
            color = (0x306566,0x529779,0x98c881,0xe1e99a)[int(t*4)]
            d.point((px+1,23-y),ink(0x194253))
            d.line((prev,23-y,px,23-y),ink(color))
            prev = px
    if flowering:
        x = 11+lean*2
        d.line((11,23,11,13,x,5),ink(0xe0b77a))
        d.ellipse((x-2,1,x+2,7),ink(0xdf774d))
        d.line((x-1,2,x-1,5),ink(0xfff7a0),2)


for d,_ in sprite('CYPRESS',96,126):
    lantern_cypress(d)
    # Advance past the old six crowns of 85 tufts without shifting any
    # later sprite in the shared atlas stream.
    for _ in range(6):
        for j in range(85):
            rand(37)
            rand(23)
            rand(4)
            if j%6==0:
                rand(27)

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
    reed_clump(d,i)
    # Keep the eight original stem samples per frame in the atlas stream.
    for j in range(8):
        rand(6,19)
        rand(-6,6)
        rand(7,22)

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
    if i==3:
        d.line((21,10,23,12),ink(0x73d495),4)
        d.line((20,12,24,12),ink(0x161632))
    else:d.point((22,10-lift),ink(0xfff1b3))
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

# Reserve the last two shelves for the Water Road. Each pose has a fixed foot pivot.
for d,i in sprite("REGENT",44,48,3):
    dark=ink(0x17132d)
    for sign in [-1,1]:
        def pt(x,y):
            return (21+sign*x,y)
        for j in (1,0):
            knee=pt(19-5*j,23+j*7+i*2)
            leg=[pt(5,22),knee,pt(12-6*j+i,42),pt(17-8*j,46)]
            d.line(leg,dark,5)
            d.line(leg,ink(0x38616a if j else 0x6e9b82),3)
            d.line(leg[:2],ink(0xe8b876))
            for x in range(3):
                a,b=knee
                d.line((a-x*sign,b,a-sign*(x+1),b+6+x*2),ink(0x46888a))
            d.line((knee,pt(21-j*6,19+j*7+i*2)),ink(0xffc185),2)
        for j in range(4):
            horn=[pt(0,30),pt(9,23),pt(7+j*3,14),pt(5+j*5,2+(j%2)*5+i*4)]
            d.line(horn,dark,5)
            d.line(horn,ink(0x347078),3)
            d.line(horn[1:],ink(0xc8b57c))
            a,b=horn[-1]
            d.ellipse((a-1,b-1,a+1,b+2),ink(0xffdb81))
    d.polygon([(21,9),(32,19),(26,30),(21,35),(15,29),(10,18)],dark)
    for j,col in enumerate((0x8f445f,0xfb794b,0xffd788,0xfffee4)):
        w=5+2*i-j
        d.polygon([(21,12+j),(21+w,21),(21,30-j),(21-w,21)],ink(col))
    if i!=2:
        for y in range(14,30,4):
            d.line((14,y,28,y+3),ink(0x275059),2)
    d.line((21,9,21,3),ink(0xffec9b),2)
    d.point((21,1),ink(0xffffff))

x0,y0,shelf=172,300,0
for d,i in sprite("HERON",30,36,2):
    for x in [13,18]:
        d.line((x,22,x-2,29,x+1,35,x-4,35),ink(0xdc956a),2)
    d.polygon([(8,16),(18,16),(29,26),(12,24),(8,22)],ink(0x262447))
    d.polygon([(10,17),(16,14),(26,22),(15,21)],ink(0x7096ac))
    a,b=(8,21) if i else (13,5)
    d.line([(10,21),(7,15),(15,12),(a,b)],ink(0xf2d6ae),4)
    d.polygon([(a,b),(a+8,b-5),(a+4,b)],ink(0x99c8ca))
    d.ellipse((a-3,b-2,a+3,b+2),ink(0xf4e8c3))
    d.polygon([(a-2,b),(0,b+4),(a-2,b+2)],ink(0xf99b56))
    d.point((a-1,b-1),ink(0x2a153b))

x0,y0,shelf=2,484,0
for d,i in sprite("FIND",20,24,12):
    wood=ink(0x915166)
    sun=ink(0xffce73)
    mint=ink(0x8adaa6)
    shade=ink(0x241937)
    if i<=1:
        for x in [3,8,12,16]:
            y=17+(x%3) if i else 1+x%6
            d.line([(10,23),(x,12 if not i else 21),(x-2,y)],mint,2)
            d.line((x-3,y,x-2,y+3),sun,2)
    elif i==2:
        d.polygon([(1,21),(15,5),(19,15),(14,21)],ink(0x726183))
        d.line((1,21,15,5,18,12),ink(0xf5e2e4),2)
        d.line((4,21,15,10),ink(0x96bbd5))
    elif i==3:
        for x,y in [(5,16),(14,14),(10,10)]:
            d.polygon([(x,y-6),(x+4,y),(x,y+7),(x-4,y+4)],ink(0xd56840))
            d.line((x-3,y,x,y-6,x+2,y-1),sun,2)
    elif i==4:
        for x,y in [(5,18),(14,12)]:
            for s in [-3,0,3]:
                d.line((x,y,x+s,y-4),ink(0xf3bc95),2)
    elif i in [5,10]:
        for x,y in [(2,12),(10,4),(4,6),(4,18)]:
            d.line((x,y,20-x,24-y),wood,3)
        d.ellipse((2,4,18,20),outline=sun,width=2)
        d.ellipse((7,9,13,15),mint if i==10 else shade)
    elif i in [6,7,11]:
        for x in [3,15]:
            d.rectangle((x,12,x+2,23),wood)
        d.rectangle((1,11,19,14),shade)
        d.line((0,10,19,10),sun,2)
        if i!=6:
            d.line((4,11,4,0,13,0,13,3),wood,2)
            d.rectangle((11,3,15,8),sun)
            d.rectangle((12,4,14,7),ink(0xfffee1))
        if i==11:
            d.line((2,13,18,13),mint,2)
    elif i==8:
        d.rectangle((0,2,19,23),shade,outline=wood,width=2)
        for x,y in [(5,13),(10,7),(15,13)]:
            d.polygon([(x,y-3),(x+2,y),(x,y+3),(x-2,y)],mint)
    elif i==9:
        d.ellipse((3,8,17,17),sun)
        d.line((5,12,15,12),wood,2)
        d.line((6,6,9,10,13,3),mint,2)

# Embedded between waterfall and basin shelves, clear of all animation gutters.
x0,y0,shelf=245,300,0
for d,i in sprite("SPIRE",34,68):
    dark=ink(0x261d47)
    rock=ink(0x754469)
    rose=ink(0xf19391)
    for x in (8,24):
        d.polygon([(x-5,67),(x,21),(x+4,21),(x+5,67)],dark)
        d.line((x-3,66,x+1,25),rock,3)
        for y in range(28,65,8):
            d.line((x-1,y,x+3,y),rose)
    d.polygon([(1,23),(4,15),(16,10),(29,15),(32,23)],dark)
    d.line((3,16,16,11,30,16),rose,2)
    d.line((0,23,33,23),rock,3)
    for x,h in [(4,7),(10,14),(16,4),(23,12),(28,6)]:
        d.line((x,h,x,19),rock,2)
        d.line((x,h,x+3,h-3),rose,2)
    for x in range(11,24,4):
        d.line((x,24,x,27+x%7),ink(0xffc782))
    d.line((16,22,16,38),ink(0xc49baa))
    for s in [-1,1]:
        d.line((16,37,16+s*6,41,16+s*4,48),rose,2)
for d,i in sprite("GRIT",16,16):
    for x,y in [(4,10),(11,8),(8,4)]:
        d.polygon([(x-3,y),(x+2,y-4),(x+1,y+5)],ink(0x88dbf6))
        d.line((x-3,y,x+2,y-4),ink(0xffefcb))
# Reserve the right side of the animation shelf. Independent ornamental
# stream keeps existing fern, seam and actor pixels byte-identical.
x0,y0,shelf=304,300,0
umber=ink(0x351e39)
iron=ink(0x583551)
brass=ink(0xca755a)
sunlit=ink(0xffdf93)
spray=ink(0x8ee1d3)
for d,i in sprite("WHEEL",28,28,6,5):
    d.ellipse((2,2,25,25),outline=umber,width=4)
    d.ellipse((3,3,24,24),outline=brass,width=2)
    for k in range(8):
        angle=(k+i/6)*math.pi/4
        def axle(r,shift=0):
            return (round(13.5+r*math.cos(angle)-shift*math.sin(angle)),
                    round(13.5+r*math.sin(angle)+shift*math.cos(angle)))
        d.line((axle(0),axle(11)),umber,3)
        d.line((axle(3),axle(11)),brass)
        d.line((axle(13,-2),axle(13,2)),iron,3)
        d.line((axle(13,-2),axle(13,1)),sunlit if k==1 else brass)
    d.ellipse((10,10,17,17),umber,outline=sunlit)
    d.rectangle((13,12,15,15),brass)
x0,y0,shelf=304,332,0
for d,i in sprite("INTAKE",63,40,3):
    r=random.Random(240+i)
    if i==0:  # cantilever with a white mineral tide line and a sheared end
        for x,h in [(4,15),(48,4)]:
            d.polygon([(x,39),(x+3,h),(x+11,h),(x+14,39)],umber)
            for y in range(h,37,5):
                d.rectangle((x+3,y,x+10,y+3),iron)
                d.line((x+3,y,x+4,y+3),brass)
        d.line((17,31,35,13,53,8),iron,4)
        d.polygon([(1,8),(25,8),(22,14),(1,15)],umber)
        d.polygon([(32,7),(61,2),(62,9),(29,14)],iron)
        d.line((1,9,23,9),sunlit,2)
        d.line((33,8,61,3),sunlit,2)
        for x in range(34,60,4):
            y=15-(x-34)//5
            d.line((x,y-4,x,y+r.randrange(2,10)),ink(0x72ae90))
    elif i==1: # orchard, with a drowned root fan and bitter orange fruit
        for x in (16,47):
            d.line((x,39,x-6,26,x,13),umber,5)
            d.line((x-4,26,x+10,14),iron,3)
            for k in range(18):
                a=x+r.randrange(-10,11)
                y=r.randrange(6,18)
                d.ellipse((a-5,y-4,a+4,y+3),ink(r.choice([0x142d3e,0x215353,0x48816a])))
                if k%4==0: d.rectangle((a,y+2,a+1,y+4),sunlit)
            for n in range(-10,13,5):
                d.line((x-4,27,x+n,35,x+n+2,39),iron,2)
        d.line((3,32,56,32),ink(0x56888a))
    else: # dry engine, stepped stacks, paired bronze lift rods
        for n in range(4):
            x=9+12*n
            h=30-n*7
            for y in range(h,40,5):
                d.rectangle((x,y,x+11,min(39,y+4)),umber)
                d.rectangle((x+1,y,x+10,min(39,y+3)),iron)
                d.line((x+2,y,x+9,y),brass)
            d.rectangle((x-2,h-3,x+11,h-1),brass)
            d.line((x-2,h-3,x+9,h-3),sunlit)
        for x in (31,38):
            d.line((x,30,x,6),umber,4)
            d.line((x,30,x,6),brass)
            d.line((x-3,5,x+3,5),sunlit,2)
# WLD1 uses free shelves in the scene page. Keep every earlier UV untouched.
before=page.copy()
def inset(name,x,y,w,h,n=1,period=0):
    global x0,y0,shelf
    x0,y0,shelf=x,y,0
    assert before.getchannel("A").crop((x-2,y-2,x+n*(w+4)-2,y+h+2)).getbbox() is None,name
    return sprite(name,w,h,n,period)
shade=ink(0x160f2c)
patina=ink(0x3f968e)
flare=ink(0xffe6ac)
bronze=ink(0xcd7041)
violet=ink(0x704488)
for d,i in inset("CARILLON",462,170,46,42):
    for x in [4,12,33,41]:
        for j in range(x%5,25,5):
            d.rectangle((x,j,x+2,j+3),shade,outline=patina)
    d.ellipse((17,1,28,12),shade,outline=bronze,width=2)
    d.polygon([(4,32),(9,25),(11,12),(16,6),(29,6),(35,13),(37,25),(43,32)],shade,outline=flare)
    for j in range(14):
        c=ink([0xaa5236,0x64324a,0x432447,0x285061][j//4])
        d.line((13+j,13,10+j,27),c,2)
        d.line((32-j,13,35-j,27),c)
    d.polygon([(13,12),(17,7),(28,7),(33,13)],bronze)
    d.line((12,14,32,14),flare)
    for x in [12,17,28,33]:
        d.line((x,16,x-1,21+(x%4)),patina)
        d.point((x,16),flare)
    d.ellipse((4,27,42,37),shade,outline=bronze,width=2)
    d.arc((5,29,41,36),180,350,flare)
    d.line((25,7,21,16,26,20,19,31),shade,4)
    d.line((24,7,20,16,25,20,18,31),flare)
    d.rectangle((21,31,24,40),bronze)
    d.ellipse((19,34,26,41),flare,outline=patina)
for d,i in inset("WIDOW",462,216,46,36):
    for sign in [-1,1]:
        for j in range(4):
            x=23+sign*(12+j*3)
            pts=(23+sign*6,17,x,2+j*7,x+sign,9+j*7,x-sign*5,13+j*7)
            d.line(pts,shade,4)
            d.line(pts,ink(0x92d9cd),2)
            d.line((x,2+j*7,x+sign,9+j*7),flare)
    d.ellipse((13,5,33,27),ink(0x241639),outline=ink(0xa6faf1),width=2)
    d.arc((16,8,29,21),182,310,ink(0xaa89eb),2)
    d.ellipse((19,10,21,12),flare)
    for x in [16,20,25,29]:d.rectangle((x,24,x+1,26),ink(0xff6994))
for d,i in inset("SCRIBE",462,256,46,40):
    for sign in [-1,1]:
        for j in range(7):
            x=22+sign*(21-j*2)
            d.polygon([(22,17),(x,1+4*j),(x-sign*6,16+j*2),(22,23)],ink(0x312858),outline=ink(0x79a9dd))
            d.line((x,1+j*4,x-sign*6,14+j*3),flare)
    d.polygon([(21,7),(27,16),(23,28),(26,33),(22,39),(18,32),(20,26),(16,17)],shade,outline=bronze)
    d.line((21,14,23,22,20,30,22,36),flare,2)
    d.rectangle((19,12,25,13),ink(0x7cf5ff))
for d,i in inset("FRACTURE",171,340,32,32,2,12):
    for j in range(6):
        x=2+j*5
        d.polygon([(x,29),(x+1,4+abs(3-j)*4),(x+5,17),(x+4,31)],ink(0x271637),outline=violet if i==0 else bronze)
        d.line((x+1,11+j,x+4,17,x+2,24),ink(0xa190fd) if i==0 else flare)
for d,i in inset("WILLOW",290,484,30,25,2,18):
    for j in range(10):
        x=(j*3+i*(j%3))%29
        y=2+(j*7)%13
        d.line((13,24,12+(x-12)//3,17,x,y),ink(0x283041),2)
        d.line((x,y,x+3,y-2),ink(0xc68983))
        d.point((x,y-1),flare)
    d.line((13,24,11,14,14+i,5),ink(0x6a494c),2)
for d,i in inset("MASK",356,376,21,18,6,8):
    color=[0xfda656,0x7ae6de,0xab9bfc,0xffca56,0x8cc5ef,0xff7466][i]
    rim=ink(color)
    # Six distinct silhouettes: slag stack, leviathan, shroud, dripping crown,
    # armillary and ash censer. Appendages get their own world-space pivots.
    if i==0:
        for x,h in ((3,4),(7,0),(13,3),(16,1)):
            d.rectangle((x,h,x+2,9),shade,outline=bronze)
            d.line((x,h,x+2,h),flare)
        d.polygon([(0,6),(20,6),(17,16),(3,16)],shade,outline=rim)
        d.ellipse((5,6,15,16),ink(0xac412b),outline=bronze,width=2)
        d.polygon([(7,13),(10,8),(11,12),(13,10),(13,14),(9,14)],flare)
        for x in (2,16):d.rectangle((x,15,x+2,17),bronze)
    elif i==1:
        d.polygon([(0,0),(7,6),(14,5),(20,1),(17,10),(20,13),(13,16),(6,16),(0,10),(4,9)],shade,outline=rim)
        for x in (4,7,11,14):d.line((x,10,x+1,14-x%2),patina)
        d.arc((2,3,18,13),180,348,flare)
        d.rectangle((8,6,11,7),ink(0xfb6685))
        for x in range(6,15,3):d.line((x,15,x-1,17),rim)
    elif i==2:
        d.polygon([(0,17),(5,4),(10,0),(16,3),(20,17),(14,14),(10,17),(6,15)],shade,outline=rim)
        d.ellipse((6,4,14,14),ink(0xd5c6f7),outline=violet)
        for x in (8,12):d.line((x,7,x,9),shade)
        d.ellipse((9,10,11,13),shade)
    elif i==3:
        d.ellipse((3,0,17,14),shade,outline=rim,width=2)
        for x in (2,6,10,14,18):
            h=3 if x in (6,14) else 1
            d.polygon([(x,h-1),(x-1,h+2),(x,h+3),(x+1,h+2)],flare)
            d.line((x,h+3,x,10+x%5),bronze,2)
        d.polygon([(4,7),(16,7),(14,14),(10,17),(6,14)],rim)
        d.line((6,10,14,10),shade)
        for x in (4,8,14,16):d.line((x,12,x,14+x%4),flare)
    elif i==4:
        d.ellipse((2,2,18,15),shade,outline=rim)
        d.ellipse((0,6,20,11),outline=bronze)
        d.ellipse((6,0,14,17),outline=patina)
        d.polygon([(10,1),(12,7),(18,9),(12,10),(10,16),(8,11),(2,9),(8,7)],flare)
        d.ellipse((9,7,11,10),shade)
    else:
        for x in range(0,21,4):
            d.line((10,10,x,1+abs(x-10)//2),bronze)
            d.point((x,abs(x-10)//2),rim)
        d.polygon([(0,9),(10,4),(20,9),(14,13),(12,17),(8,17),(6,13)],shade,outline=rim)
        d.ellipse((6,6,14,12),ink(0xff6341),outline=flare)
        d.rectangle((10,7,11,11),shade)
        d.line((6,15,14,15),flare)
for d,i in inset("HALO",474,398,32,32):
    # Alpha-only falloff lets the same small tile carry cold, salt and ember light.
    for y in range(32):
        for x in range(32):
            f=max(0.,1-((x-15.5)**2+(y-15.5)**2)/225)
            if f:d.point((x,y),ink(0xffffff,round(255*f*f)))
for d,i in inset("RELIC",462,434,12,16,3):
    d.line((2,0,7,4,6,10),shade,3)
    d.line((3,0,7,4,6,10),bronze)
    if i==0:
        d.ellipse((2,6,10,15),shade,outline=flare)
        d.line((7,6,5,12),patina)
    elif i==1:
        d.polygon([(6,4),(11,10),(6,15),(2,9)],shade,outline=patina)
        d.rectangle((5,7,7,12),flare)
    else:
        d.polygon([(2,5),(11,5),(7,15)],shade,outline=bronze)
        for j in range(3):d.line((3+j,6+j*3,10-j,7+j*3),flare)
# Eight pixels of inner shadow and a ragged sunward rim form a single crown tuft.
for d,i in inset("BOUGH",2,282,23,14,4,8):
    pr=random.Random(1740+i)
    for j in range(42):
        x=pr.randrange(2,21)
        f=abs(x-11)
        y=(7-abs(x-11)//2 if i==2 else (2+f//2 if i==1 else 5))+pr.randrange(-1,4)
        if i==3: y=6+pr.randrange(-3,3)
        c=ink([0x575078,0x9c94b8,0xe7e4ef,0xfffff5][j//11])
        if i==1:d.line((x,y,x+(1 if x>=11 else -1)*3,y+2),c,2)
        elif i==2:d.polygon([(x,y),(x+1,y+2),(x-2,y+5)],c)
        elif i==3:d.line((x,y,x+1,y-3),c,2)
        else:d.ellipse((x-2,y-2,x+2,y+1),c)
    for x in range(2,22,3):d.point((x,pr.randrange(4,11)),ink(0xffefd2))
def cambium(d, twists=5, lean=0.23, sun=-0.56):
    """Orthographic relief of a fluted bole. Bake facets in the old cut.

    Grain flows round the heart of the old branch. A low sun catches
    the west-facing ridges, and cool bounced light fills the far edge.
    """
    palette = (0x291a32, 0x412137, 0x5a2f42, 0x753b48,
               0x9c5048, 0xbf694d, 0xe49557)
    def relief(x, y):
        r = min(.99, max(-.99, (x-7.5)/6.1))
        angle = math.asin(r)
        bend = (x-7)*math.exp(-((x-7)**2*.075 + (y-11)**2*.033))
        phase = (angle-.29*bend)*twists*2 + lean*y + .31*math.sin(y*.49+angle*3)
        depth = math.sqrt(1-r*r)*5
        lip = math.sin(phase) + .25*math.sin(phase*2+.36)
        return depth+.65*lip, lip
    for y in range(22):
        for x in range(2,14):
            _, lip = relief(x, y)
            dx = relief(x-.5, y)[0]-relief(x+.5, y)[0]
            dy = relief(x, y-.5)[0]-relief(x, y+.5)[0]
            light = (sun*dx-.34*dy+.55)/math.sqrt(1+dx*dx+dy*dy)
            tone = .7+3.4*light+1.25*lip
            if x in (2,13):
                tone = 0 if x==2 else 1
            elif x==3 and y%9 not in (6,7):
                tone = max(tone,4+(y//3)%3)
            d.point((x,y), ink(palette[min(6,max(0,round(tone)))]))


for d,i in inset("BOLE",283,320,16,22):
    d.polygon([(2,0),(13,0),(14,16),(15,21),(0,21),(2,13)],ink(0x291b32))
    cambium(d)
    d.ellipse((4,7,10,14),ink(0x221429),outline=ink(0xbd6842))
    d.arc((5,9,9,14),30,220,ink(0xffbd73))
for d,i in inset("HATCHET",283,346,17,26):
    d.line((2,25,13,4),ink(0x1f142d),5)
    d.line((2,25,13,4),ink(0xdd8f4d),2)
    d.polygon([(6,7),(12,2),(15,4),(16,13),(14,14),(11,9)],ink(0x635575),outline=ink(0x231932))
    d.line((15,4,16,11,13,14),ink(0xdffff9),2)
    d.line((9,6,12,10),ink(0xffb757),2)
raw=page.tobytes()
Path("app/src/main/assets/prisma/lanternfen.rgba.gz").write_bytes(gzip.compress(raw,mtime=0))
meta="""// SPDX-License-Identifier: Apache-2.0
// Generated by tools/lanternfen.py. Coordinates exclude the transparent gutters.
package com.shamelessabyss.vesperwake

internal enum class FenArt(val x:Int,val y:Int,val w:Int,val h:Int,val frames:Int,val ticks:Int) {
""" + ",\n".join(sprites) + "\n}\n"
Path("app/src/main/java/com/shamelessabyss/vesperwake/FenArt.kt").write_text(meta,encoding="utf8",newline="\n")
print(hashlib.sha256(raw).hexdigest(),page.height)
