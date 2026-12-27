// SPDX-License-Identifier: Apache-2.0
#pragma once

#include "eidolith_beds.hpp"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <vector>

namespace eidolith::lumen::strata {

// One private background record, consumed by the worker. World anchors are
// presentation-only. Reduced motion uses a frozen tick supplied by the game.
inline constexpr unsigned kCommand = 12u;
struct Clock {
    uint32_t left = 0, top = 0, tick = 0;
    bool anchored = false;
    Clock() = default;
    Clock(uint32_t x,uint32_t y,uint32_t time) noexcept :
        left(x),top(y),tick(time),anchored(true) {}
    template<class Q>
    void accept(const Q& q) noexcept {
        if (!(q.x0 >= -2147483648.f && q.x0 < 2147483648.f &&
              q.y0 >= -2147483648.f && q.y0 < 2147483648.f &&
              q.x1 >= 0.f && q.x1 < 1440.f)) return;
        left = uint32_t(int32_t(q.x0));
        top = uint32_t(int32_t(q.y0));
        tick = uint32_t(q.x1);
        anchored = true;
    }
};

// Append to the original Prisma page once, before its nearest-filtered GPU
// upload. 16-pixel motifs, 16 NESW combinations, 3 stone cuts or 8 motion
// frames. No per-frame procedural rasterization or extra sampler.
constexpr int width = 448, head = 420, size = 16, cols = width/size;
constexpr int cycle(int material) noexcept {
    return material == 1 ? 0 : material == 2 ? 1 :
           material >= 24 && material <= 27 ? material-22 : -1;
}
// Keep only the directional bits that change the sampled image. Vapor
// has no contacts. Lava needs a lip. Oil and acid need both banks too.
constexpr int keep(int m) noexcept {
    return (m==24 || m==25) ? 0 : m==2 ? 1 : (m==26 || m==27) ? 11 : 15;
}
constexpr int count(int m) noexcept {
    return keep(m)==11 ? 8 : keep(m)+1;
}
constexpr auto offsets() noexcept {
    std::array<int,33> out{};
    for (int m=1; m<=31; ++m) out[m+1]=out[m]+count(m)*(cycle(m)<0 ? 3 : 8);
    return out;
}
constexpr auto page=offsets();
constexpr int sprites=page[32];
// Fill the unused tail of the final row with six frames of two edge
// treatments, in two orientations. West and south mirror the samples.
constexpr int glints=2*2*6;
constexpr int cutsEnd=head+((sprites+cols-1)/cols)*size;
// Six 64x12 river reflections and four 16x12 backlights. One strip
// of 21 KiB on the existing terrain upload, including every motion cut.
constexpr int strip=12, reflections=6*64, height=cutsEnd+strip;
static_assert(reflections+4*size==width);
static_assert((sprites+glints)*size*size <= (cutsEnd-head)*width);
static_assert((height-head)*width*4 <= 1536*1024);

// These values never depend on the clock, camera or active material.
// Use one read-only table, with no lazy initialization or worker state.
// A cut always has the same inward bias under nearest filtering.
struct PackTable {
    struct Axis { float lo,hi; };
    Axis u[cols]{}, v[(cutsEnd-head)/size]{};
    float pigment[16*255+1]{};
    constexpr PackTable() noexcept {
        for(int i=0;i<cols;++i) {
            const float x=float(i*size);
            u[i]={(x+.05f)/width,(x+size-.05f)/width};
        }
        for(int i=0;i<(cutsEnd-head)/size;++i) {
            const float y=float(head+i*size);
            v[i]={(y+.05f)/height,(y+size-.05f)/height};
        }
        for(int i=0;i<=16*255;++i) pigment[i]=float(i)/(16*255);
    }
};
inline constexpr PackTable packed{};
static_assert(sizeof(packed)<=17*1024);

constexpr int slot(int m, int frame, int mask) noexcept {
    const int face=keep(m)==11 ? (mask&3)|((mask&8)>>1) : mask&keep(m);
    return page[m]+frame*count(m)+face;
}
constexpr bool natural(beds::Bed b) noexcept {
    if (!b.material || b.material>31) return false;
    const bool passable=b.material==1 || (b.material>=24 && b.material<=26);
    // Watershed projects Corrosive to Lava on a solid bed. Accept that
    // presentation as well as the air projection of a free liquid.
    if (b.tile<0) return passable || b.material==27;
    if (passable) return false;
    return b.tile<240 && (b.tile<144 || b.tile>=192);
}
constexpr int pixelIndex(int image, int x, int y) noexcept {
    return ((head + image/cols*size + y)*width + image%cols*size + x)*4;
}
inline uint32_t mix(uint32_t v) noexcept {
    v = (v ^ (v >> 16)) * 0x7feb352du;
    v = (v ^ (v >> 15)) * 0x846ca68bu;
    return v ^ (v >> 16);
}

// The values here follow Rust CosmoMatter, not inventory slots. OreVein is
// the exposed geology of a host rock. Hidden Lumen has no special case.
constexpr unsigned ground[] = {
    0,        0x24859c, 0xda492b, 0x955b47, 0x78758c, 0x81bed5, 0xb35967, 0xd6a35b,
    0x6856a1, 0x423a5d, 0x423854, 0x835844, 0x714538, 0xb55c44, 0xa08268, 0x615159,
    0x55354a, 0xd9c9ae, 0x516078, 0x49415f, 0x326079, 0xaa806b, 0xa06137, 0x3c2e3a,
    0xb2e6e2, 0x70637b, 0x3a2e63, 0x96bd43, 0x6c3440, 0x8a7882, 0xb45323, 0x645060
};
static_assert(sizeof(ground)/sizeof(unsigned) == 32);
constexpr unsigned lift(unsigned rgb, int by) noexcept {
    return (unsigned(std::clamp(int(rgb>>16)+by,0,255))<<16) |
           (unsigned(std::clamp(int((rgb>>8)&255)+by,0,255))<<8) |
            unsigned(std::clamp(int(rgb&255)+by,0,255));
}

struct Gem {
    unsigned rgb;
    unsigned alpha = 255u;
};

// Hairline cleavage in the rock faces. The middle two pixels of each
// connected edge meet the adjacent vein irrespective of the other variant.
inline int seam(int x, int y, int f, int mask) noexcept {
    const int dx = x - 8, dy = y - 8;
    // A four-way deposit curves around two opposite corners. Keep its
    // ports aligned with straight runs and forks across material variants.
    if (mask==15 && f!=1) {
        const int a=f==0 ? x : 16-x;
        const int l=a*a+y*y, h=(16-a)*(16-a)+(16-y)*(16-y);
        return std::min(std::abs(l-64),std::abs(h-64))/11;
    }
    const int bias = f - 1;
    const int arcX = std::min(std::abs(dx),8-std::abs(dx)) / 2;
    const int arcY = std::min(std::abs(dy),8-std::abs(dy)) / 2;
    const int across = (mask & (dx<0 ? 8 : 2)) ? std::abs(dy-bias*arcX) : 16;
    const int down = (mask & (dy<0 ? 1 : 4)) ? std::abs(dx+bias*arcY) : 16;
    return std::min(across,down);
}

// Glassy crust fractures towards an off-center junction. Each spoke
// shares its port with the next cut but bends around a different chip.
inline int fracture(int x,int y,int f,int mask) noexcept {
    const int cx=5+(mask*3+f)%7, cy=5+(mask+5*f)%7;
    const auto spur=[](int a,int b,int end,int port) {
        if (a>end) return 16;
        const int bend=std::min(a,end-a)/3;
        const int pin=(8*(end-a)+port*a+end/2)/end;
        return std::abs(b-pin-(port<8 ? bend : -bend));
    };
    int d=16;
    if (mask&1) d=std::min(d,spur(y,x,cy,cx));
    if (mask&2) d=std::min(d,spur(15-x,y,15-cx,cy));
    if (mask&4) d=std::min(d,spur(15-y,x,15-cy,cx));
    if (mask&8) d=std::min(d,spur(x,y,cx,cy));
    return d;
}

// A two-height joint on each shared rock edge. A high port always
// follows a low one, so all possible pairs fit the existing three cuts.
// Key both sides by the same world edge, including across signed zero.
inline int bedding(uint32_t x,uint32_t y,int m) noexcept {
    const bool vertical=m==19;
    const auto along=vertical ? y : x, across=vertical ? x : y;
    const uint32_t addr=along*0x128511bdu+across*0x871358fbu+uint32_t(m);
    const auto high=[](uint32_t edge){return mix(edge)>>31;};
    if(high(addr))return high(addr-0x128511bdu) ? 0 : 2;
    return int(high(addr+0x128511bdu));
}

// Relative to a single 16px face, one run of stone, shale or columnar
// basalt. The ports and short shoulders meet even if a run turns back.
constexpr int fold(int f,int along) noexcept {
    return f==1 ? 9-(along>=2)-(along>=8)-(along>=11) :
           f==2 ? 6+(along>=5)+(along>=7)+(along>=13) :
           9+(along>=5 && along<12 ? 1 : 0);
}

inline Gem solid(int m,int f,int mask,int x,int y) noexcept {
    const auto seed = uint32_t(m*139 + f*331);
    const int pepper = int(mix(seed + uint32_t(x+16*y)) & 63u);
    const int flake = int(mix(seed + uint32_t(x/3+8*(y/2))) & 15u);
    const int r = pepper/4 + flake - 15;
    const int lamina = (y + ((x+3*f)/6)%2 + f) & 7;
    const int fault = (x + y/2 + (y>7 ? 2 : 0) + f*5) & 15;
    const int fleck = (x + 2*y + f*3) & 15;
    unsigned c = lift(ground[m],r);
    switch (m) {
        case 3: case 11: case 12: case 16: {  // humus, topsoil, loam, peat
            if (flake<3) c = lift(c,-18);
            if (pepper==4 || (pepper<4 && m==3)) c = m==16 ? 0x86526a : 0xc38968;
            if (m==16 && (lamina==2 || lamina==3) && pepper<38) c=0x944d5b;
            const int root = 3+4*f+(y/3)%2;
            if (!(mask&1) && y<10 && (x==root || (y<7 && x==root+4-y/2)))
                c = m==16 ? 0xb67b66 : 0xdfac72;
            if ((m==12 || m==16) && lamina==6 && pepper>39) c=0xa77977;
            if (m==11 && y<2 && !(mask&1)) c=pepper<28 ? 0x71975d : 0x56754c;
            break;
        }
        case 4: { // Interleaved plates of country rock.
            const int line=fold(f,x), dy=y-line;
            const int cleft=f==1 ? 8+dy/2 : 4+3*f+(line-y)/3+(y<3 ? 1 : 0);
            if(dy<0 && x>=cleft)c=lift(c,9);
            if(dy>0 && x<cleft)c=lift(c,-9);
            const bool broken=f==0 && x>5 && x<14;
            if(!dy && !broken)c=lift(c,pepper<13 ? -15 : -31);
            if(dy==1 && !broken && flake<10)c=lift(c,18);
            if(dy==-2 && f && x>4 && x<12)c=lift(c,-18);
            if(dy<0 && x==cleft && y>2+f)c=lift(c,f ? -32 : -11);
            if(f && dy<0 && x==cleft+1 && y>3+f)c=lift(c,13);
            if((f==2 && y==12-x/4 && x<7) || (f==1 && x>8 && y==13-x/5))c=lift(c,-21);
            if(!f && x>7 && x<13 && y==6+(x-7)/2)c=lift(c,-16);
            if(pepper==9)c=lift(c,18);
            break;
        }
        case 17: { // Chalk lenses and fine calcite dust.
            const int ledge=5+f*2+(x>7?1:0)+((x+f)/6)%2;
            if(y==ledge && pepper>23)c=lift(c,-22);
            if(y==ledge-1 && flake<6)c=lift(c,16);
            if(pepper<6)c=lift(c,23);
            const int dx=x-4-f*4, dy=y-10+f*3;
            const int grain=dx*dx+3*dy*dy;
            if(grain<12 && f==2)c=dy<=0 ? 0xe0d3b7 : 0x988675;
            if(grain<5 && f==2)c=0xb1a294;
            if(f==1 && x>3 && x<13 && y==3+x/3)c=lift(c,-17);
            if(f==0 && x<9 && y==11-x/4)c=lift(c,-23);
            break;
        }
        case 18: { // Splayed shale leaves, pale on the sheared edge.
            const int d=y-fold(f,x);
            const bool split=f || x<4 || x>12;
            if(d>=-3 && d<0)c=lift(c,6);
            if(d==0 && split)c=lift(c,-24);
            if(d==-1 && split && flake>5)c=lift(c,18);
            if(d==2 && x>2+f && x<13)c=lift(c,-18);
            if(d==3 && x>5 && pepper>23)c=lift(c,12);
            if((y==3+x/6 && f==0 && x<10) || (y==12-(x+f)/7 && f==2 && x<8))c=lift(c,-18);
            if((f==0 && y==6 && x>5 && x<12) || (f==1 && y==3 && x<9))c=lift(c,18);
            if(pepper==3)c=lift(c,18);
            break;
        }
        case 19: { // Basalt columns change course at cooling joints.
            const int d=x-fold(f,y);
            const int split=5+2*f+x/5;
            if(d==0)c=lift(c,-26);
            if(d==1)c=lift(c,20);
            if(d>=2 && d<=4)c=lift(c,11);
            if(d<0 && d>=-3)c=lift(c,-12);
            if(y==split && d<0)c=lift(c,-16);
            if(y==split+1 && d<0 && flake>4)c=lift(c,13);
            if(flake<3)c=lift(c,-8);
            break;
        }
        case 28: { // Dark glass breaks into plates around a glowing, solid fault.
            const int d=fracture(x,y,f,mask);
            const int facet=(x+2*y+3*f+mask)%17;
            if (facet<5) c=lift(c,-13);
            if (facet==5 && flake<6) c=lift(c,17);
            if (flake<3) c=lift(c,-11);
            if (pepper==17) c=lift(c,17);
            if (d==3 && pepper<22) c=0x542338;
            if (d==2) c=pepper<25 ? 0x8c3941 : 0x491c32;
            if (d==1) c=pepper<19 ? 0xbb503c : 0x722238;
            if (!d) c=pepper<15 ? 0xffad67 : pepper<44 ? 0xf07448 : 0xd45340;
            break;
        }
        case 9: { // Obsidian breaks in crescent-shaped, violet glass facets.
            const int dx=x+5-f*8, dy=y-(f==1 ? 17 : -3);
            const int radius=dx*dx+dy*dy;
            if (radius<94 && f) c=lift(c,-12);
            if (radius>=94 && radius<113 && f==1) c=lift(c,flake<9 ? 12 : 5);
            if (radius<63 && radius>48 && pepper<29 && f==2) c=lift(c,13);
            if (f!=1 && x>3+f && x<12 && y==12-(x+2*f)/3) c=lift(c,-16);
            if (f==1 && fleck==8 && y<7) c=lift(c,11);
            if (fault<4 && f==0)c=lift(c,-10);
            break;
        }
        case 10: case 31: {
            const int crack=m==10 ? (y + (x/8)*2 + f)%5 : fault;
            if (!crack) c=lift(c,-35);
            else if (crack==1) c=lift(c,22);
            if (m==31) {
                const int d=seam(x,y,f,mask);
                if (!d || ((mask!=15 || f==1) && std::abs(x-7)+std::abs(y-8)<=2))
                    c=pepper<24 ? 0xffdf8b : 0xd1944b;
                else if (d==1) c=pepper<20 ? 0xb97046 : 0x402b43;
            }
            break;
        }
        case 5: case 8: case 20: case 30: {  // panes, shard faces, resin inclusions
            const int slant=(x+y/2+f*3)&7;
            c=lift(c,slant<3 ? (f==2?20:10) : -5);
            if (m==5) {
                const int hairline=f ? 3+y/3+(y>8?2:0) : 12-y/2;
                if (f!=2 && x==hairline && y>2+f && y<15-f) c=0xd3fff7;
                if (f!=2 && x==hairline+1 && y>6 && y<13) c=0x4e90ba;
                if (f==0 && y==8-x/3 && x>2 && x<10) c=0xc2ebf2;
                if ((f==2 && flake>11) || pepper==10) c=lift(c,26);
                if (!(mask&1) && y<2 && pepper>18) c=0xd5faff;
            } else if (m==30) {
                const int ring=(x-7)*(x-7)+(y-8)*(y-8);
                if (ring>=10 && ring<19) c=0xef9532;
                if (ring<9) c=0xffd261;
                if (pepper==5) c=0xffef99;
            } else {
                const int facet=std::abs(x-5-2*f)*2+std::abs(y-9+f);
                if (f==2 && facet<7) c=x<9 ? (m==8 ? 0xb7abf8 : 0x6fd6da)
                                           : (m==8 ? 0x8872de : 0x2a8baa);
                if (f==1 && fleck==10 && x>5 && x<11) c=lift(c,39);
                if ((f==2 && facet==6) || pepper==5) c=m==8 ? 0xb9a7f1 : 0xa9eada;
            }
            break;
        }
        case 6: { // branching coral, with pale buds and a dark skeleton
            const int trunk=4+f*3+y/5;
            const int sprout=std::abs(x-trunk);
            if (sprout<=1 && y>=4) c=x<trunk ? 0xffac89 : 0xcf716b;
            const int shoot=y-sprout;
            if ((shoot==7 || shoot==8 || shoot==2) && sprout<=4) c=0xf98b75;
            if ((shoot==6 || shoot==1) && sprout==4) c=0xffedbe;
            if (y==3 && x==trunk) c=0xffda99;
            if (pepper<5) c=0x82394c;
            break;
        }
        case 21: { // Broken shell beds with occasional ribbed fans.
            if(pepper<7)c=lift(c,25);
            const int trace=(3*x+y+f*7)&15;
            if(trace<3 && flake>12)c=lift(c,-32);
            if(f==2){
                // A splayed fossil scallop, its hinge still buried in silt.
                const int dx=x-8, dy=11-y+x/5-2;
                const int rim=dx*dx+dy*dy;
                if(dy>=1 && std::abs(dx)<=dy && rim<=54){
                    const bool rib=dx==0 || std::abs(dx)==(dy+1)/2 || std::abs(dx)==dy;
                    c=rim>=42 ? 0xe3c49d : rib ? 0xc99676 : 0x895550;
                }
                if(y==11 && x>=6 && x<=10)c=0x8c5751;
                if(y==12 && x>5 && x<11)c=0xc3a08a;
            }else if(f){
                const int edge=10-(x-2)/3;
                if(x>2 && x<11 && y==edge)c=0x8c5d55;
                if(x>4 && x<9 && y==edge-1)c=0xe1bc91;
                if(x>8 && x<14 && y==5+x%2)c=0xb48976;
            }else{
                if(flake>10 && lamina==3)c=lift(c,23);
                if(x>=3 && x<=5 && y==5)c=0xcca58a;
                if(x>7 && x<13 && y==9+x/6)c=0x855750;
            }
            break;
        }
        case 7: // coarse dune grains and salt
            c=lift(c,pepper-29+(lamina==3 ? 13 : 0));
            if (pepper<4) c=0xa76536;
            if (pepper>=59) c=0xffe19a;
            break;
        case 13: case 14: // compressed wet clay and fine parallel silt
            if (m==13) {
                if (lamina<=2) c=lift(c,18);
                if (lamina==6 || (fault==1 && y<6)) c=lift(c,-27);
                if (lamina==1 && flake<5) c=0xf3a06e;
            } else c=lift(c,((lamina%4)*12)-18);
            break;
        case 15: { // Voronoi stones have rounded shoulders and a cast edge
            int near=999, next=999, ax=0, ay=0;
            unsigned hue=0;
            for (unsigned i=0; i<21; ++i) {
                const uint32_t point=mix(seed + i*191u);
                const int dx=((x-int(point&15)+24)%16)-8;
                const int dy=((y-int((point>>4)&15)+24)%16)-8;
                const int d=dx*dx+dy*dy;
                if (d<near) {
                    next=near; near=d; ax=dx; ay=dy; hue=(point>>8)&3u;
                } else next=std::min(next,d);
            }
            constexpr unsigned stones[]={0x877581,0xa79891,0x887c77,0x6c6279};
            c=(next-near<2 || near>15) ? 0x473846 : lift(stones[hue],r/2-ay*12-ax*9-near);
            break;
        }
        case 22: case 23: { // timber and cracked charcoal
            const int ring=std::abs(x-8)+std::abs(y-9)/3;
            if ((ring+f)%4==0) c=lift(c,m==22 ? -26 : -15);
            if (ring==1 || (ring+f)%4==1) c=lift(c,m==22 ? 25 : 13);
            if (m==23 && lamina==5 && pepper<31) c=0x815358;
            break;
        }
        case 29:
            if (pepper<7) c=0x564957;
            if (lamina==2 && pepper>45) c=0xd1b6a7;
            break;
        default: break;
    }
    return {c};
}

inline Gem erode(Gem g,int crest,int mask,int x,int y) noexcept {
    // Erosion is irregular. Never frame a whole connected patch in tile boxes.
    auto c=g.rgb;
    if (!(mask&1) && y<=crest) c=lift(c,y==0 ? 27 : 13);
    if (!(mask&4) && y>13+crest/2) c=lift(c,-26);
    if (!(mask&8) && x==0) c=lift(c,16);
    if (!(mask&2) && x==15) c=lift(c,-21);
    return {c};
}

// A current traverses a connected run. Its boundary phase is common to
// both tiles. The body stays translucent and the lip only breaks against
// air and banks. Never displace the simulation's measured fill height.
inline Gem moving(int m,int f,int mask,int x,int y) noexcept {
    constexpr int crest[]={0,0,1,2,3,3,2,1};
    const int wave=crest[((x/2+f)&7)];
    const int flow=(x+16-2*f)&15;
    const int vein=(y+wave+x/6)&15;
    const int foam=(x+f+3*y)&15;
    if (m==24 || m==25) {
        const int dx=x-6-wave, dy=((y+2*f)&15)-8;
        const int puff=dx*dx+dy*dy;
        const int rim=(dx+4)*(dx+4)+(dy+3)*(dy+3);
        const int alpha=std::max(2,65-2*puff)+std::max(2,46-2*rim);
        return {lift(ground[m],wave*6),unsigned(alpha)};
    }
    if (m==2) {
        // Cooling rafts shear apart in a continuous 128-unit current.
        // Separate the exposed gold meniscus from submerged red folds.
        // Keep both horizontal ports in phase, and feather the buried
        // joins to the same pigment where successive currents cross.
        const int u=(3*x+16*f)&127;
        const bool top=!(mask&1);
        constexpr int crestY[]={6,6,5,5,6,8,8,9,9,8,7,6,6,5,4,5};
        const int i=u/8;
        const int foldY=(crestY[i]*(8-u%8)+crestY[(i+1)&15]*(u%8))>>3;
        const int d=y-foldY;
        if (top && !y) return {0xffed9cu};
        if (top && y==1) return {u<11 || (u>=66 && u<91) ? 0xffe78bu : 0xffb642u};
        if (y==15 || !y) return {0xe95029u};
        if (top) {
            const int bend=u+2*d;
            if (bend>=14 && bend<62 && d>=-1 && d<=1)
                return {d==0 ? 0xa82f32u : 0xd83d29u};
            if (d==-2 && u<69) return {u<47 ? 0xffb32eu : 0xff8825u};
            if (d==1 && u>81 && u<117) return {0xffca43};
            if (d>=-2 && d<=2) return {0xff8023};
            if (y==11+crest[(i+1)&7] && u>52 && u<102) return {0xc3392d};
        } else {
            // Below the lip only the lower-temperature stream is visible.
            const int bend=u-3*d;
            if (bend>=31 && bend<102 && d>=0 && d<=2)
                return {d==0 || bend<64 ? 0xcb372cu : 0xb53432u};
            if (u<15 && d==3) return {0xbc2c32};
            if (d==-1 && u<67) return {0xf67223u};
            if (u>=86 && y==11-crest[i&7]) return {0xf96822u};
        }
        return {lift(0xe95029u,crest[i&7]*3)};
    }
    const bool bank=(!(mask&8) && x<=1) || (!(mask&2) && x>=14);
    const bool surface=!(mask&1);
    const bool lip=surface && (y==0 || (y<=2 && foam<3));
    const bool breaker=bank && surface && y<=wave+1;
    const bool thread=(vein==4 && flow<10) || (vein==12 && flow<6);
    if (m==26) {
        if (lip || breaker) return {0xbd8cb3,217u};
        return {thread ? 0x48728fu : lift(0x342748,wave*3),197u};
    }
    if (m==27) {
        if (lip || breaker) return {0xebff98,243u};
        return {thread ? 0xd2f86fu : lift(0x6a9e36,wave*4),187u};
    }
    if (!(mask&4)) {
        // A live C4 water cell has unsupported space beneath it. Vertical
        // streaks and spray stay inside the measured volume, including
        // fractional water disturbed by digging. Never fill an air cell.
        const int drop=(y+16-2*f)&15;
        if (lip || (bank && drop<4)) return {0xd3fffc,226u};
        if ((x+drop/8)%5==1 && drop<11) return {0x85dfed,176u};
        if (drop>12 && (foam&3)==0) return {0xc7fff9,182u};
        return {lift(0x2576a2,(x%4)*7),139u};
    }
    // Shared hairline, several lengths of broken reflection and occasional
    // suspended bubbles. Keep the broad pool clear behind the swimmer.
    if (breaker) return {0xd3fffc,236u};
    if (bank && (foam<4 || flow<2)) return {0x9de2dc,187u};
    if (surface) {
        // Three narrow ripples across eight tiles. A world step advances
        // the phase by 48 units, exactly the width of this cut (3*16).
        const int phase=(3*x+16*f)&127;
        if (!y) return phase<30 || (phase>47 && phase<54)
            ? Gem{0xe1fffa,240u} : Gem{0x67d1d8,208u};
        if (y==1 && phase<39) return {0x87ede8,207u};
        if (y==2 && (phase<14 || (phase>93 && phase<114))) return {0x73cddd,174u};
        if (y==3 && phase>65 && phase<84) return {0x96e4da,155u};
        if (y<6) return {lift(0x3199b7,crest[phase/16]*8-y*4),146u};
        if ((f==2 || f==5) && thread && flow<5) return {0x50a6b5,147u};
    } else {
        if (f==2 && ((x==6 && y==3) || (x==9 && y==9))) return {0x8bd1db,155u};
        if ((f==1 || f==6) && vein==8 && flow<8) return {0x32849d,138u};
    }
    return {lift(0x1d6085,wave),surface ? unsigned(131+2*y) : 161u};
}

// A local reflection on the water side of an actual interface. White
// pigment allows the instance to borrow color from the touching material.
inline Gem ripple(int frame,bool bubble,int along,int depth) noexcept {
    if (bubble) {
        const int t=(frame+3)%6;
        const int dx=along-4-frame/3, dy=depth-2-frame;
        const int sx=along-11+t/4, sy=depth-1-t;
        const int r=dx*dx+dy*dy, s=sx*sx+sy*sy;
        if (frame>=2 && frame<=4 && r>=2 && r<=5)
            return {0xfffff0,unsigned(dy<0 ? 218 : 131)};
        if ((frame==1 && r==1) || (t==2 && s<=1) || (t==3 && s==0))
            return {0xffffff,169u};
        if (frame==5 && depth==8 && (along==3 || along==7)) return {0xffffff,155u};
        if (depth<2) return {0xffedd2,unsigned((along+frame)%5 ? 146 : 183)};
        if (depth<6) return {0xffe4c5,unsigned(72-10*depth)};
    } else {
        constexpr int wave[]={0,0,1,2,2,1};
        const int peak=wave[(along/3+frame)%6];
        const int offset=(along+2*frame)%13;
        if (!depth) return {0xffffff,unsigned(125+peak*20)};
        if (depth==1 && offset<8) return {0xe3ffff,123u};
        if (depth==2+peak && offset<5) return {0xffffff,181u};
        if (depth==5+peak && offset==10) return {0xf8fff9,149u};
        if (depth<5) return {0xc7ffef,unsigned(74-13*depth)};
    }
    return {0,0};
}

// Broken sky across a four-tile reach. Six cuts move the thin illuminated
// edges in opposite directions, with quieter, wider facets below. Keep
// the first texel clear for the existing crest and preserve the swimmer.
inline Gem skyGlass(int f,int x,int y) noexcept {
    if (!y) return {0,0};
    constexpr int lift[]={0,1,1,0,-1,-1};
    const int a=lift[f], b=lift[(f+2)%6], c=lift[(f+4)%6];
    const int nearU=(x+64+a*2)&63, farU=(x+64-b*3)&63;
    if (y==1 && (nearU<12 || (nearU>34 && nearU<43))) return {0xffffef,158};
    if (y==2 && ((farU>15 && farU<28) || farU>58)) return {0xfffff6,214};
    if (y==3 && nearU>21 && nearU<25) return {0xfffff8,172};
    if (y==3+b && nearU>48 && nearU<54) return {0xfffafd,186};
    if (y==5+a && farU>25 && farU<40) return {0xf1f9ff,135};
    if (y==6+a && nearU>30 && nearU<35) return {0xfffafd,173};
    if (y==7+c && (nearU<8 || nearU>60)) return {0xb5eeff,141};
    if (y==8+b && farU>43 && farU<47) return {0xcfeeff,128};
    if (y==10+c && nearU>16 && nearU<21) return {0x8abcee,92};
    // Split the disk into displaced shelves, never a repeated solid wedge.
    if (y==3 && nearU>24 && nearU<43) return {0xffffec,129};
    if (y==4+c && farU>26 && farU<36) return {0xfff1ba,199};
    if (y==7+b && nearU>34 && nearU<42) return {0xe8fcff,151};
    if (y==9+c && farU>28 && farU<32) return {0xfff3ec,114};
    if (y==5+b && nearU>8 && nearU<12) return {0xb9dffa,128};
    if (y<5) return {0xdbeaff,unsigned(78-11*y)};
    return {0,0};
}

// Soft backlight and filaments behind the existing CRB1 sprite. Pointed
// orchid petals and two looping coils echo the actual silhouette. Both
// stay inside the air tile, with a clear border even in the ripe cut.
inline Gem nimbus(bool rot,bool ripe,int x,int y) noexcept {
    if (!x || !y || x==15 || y==11) return {0,0};
    const int dx=2*x-15, dy=2*y-(ripe ? 9 : 11);
    const int d=dx*dx+2*dy*dy;
    const int soft=std::max(0,(ripe ? 201 : 162)-d*4/5);
    if (rot) {
        const int u=x-6, v=y-5;
        const int loop=u*u+v*v;
        if (ripe && ((loop>=17 && loop<=21 && x<6) ||
                     (x==13 && y==3) || (x==12 && y==8))) return {0xffe8a0,228};
        return {0xff9230,unsigned(soft)};
    }
    if (ripe && ((std::abs(dx)==2*y+1 && y<5) ||
                 (std::abs(dx)==11 && (y==3 || y==7)))) return {0xcabaff,229};
    return {0xad5dff,unsigned(soft)};
}

inline void encode(uint8_t* dst,Gem p) noexcept {
    dst[0]=uint8_t(p.rgb>>16);
    dst[1]=uint8_t(p.rgb>>8);
    dst[2]=uint8_t(p.rgb);
    dst[3]=uint8_t(p.alpha);
}

// A one-pixel rim changes with the east and west contacts. Generate the
// interior row once for all four lateral cuts. No per-page image cache.
inline void stamp(std::vector<uint8_t>& bytes,int m,int f) noexcept {
    std::array<int,size> crest{};
    for(int x=0; x<size; ++x) crest[x]=int(mix(uint32_t(m*139 + f*331 + x/2))%3u);
    for(int y=0;y<size;++y) for(int north=0;north<2;++north) {
        std::array<Gem,size> cut{};
        for(int x=0;x<size;++x) cut[x]=solid(m,f,north,x,y);
        for(int vertical=north;vertical<=5;vertical+=4) {
            std::array<uint8_t,size*4> row{};
            for(int x=0;x<size;++x)
                encode(row.data()+4*x,erode(cut[x],crest[x],vertical|10,x,y));
            for(int side=0; side<4; ++side) {
                const int mask=vertical|((side&1)<<1)|((side&2)<<2);
                auto* dst=bytes.data()+pixelIndex(slot(m,f,mask),0,y);
                std::memcpy(dst,row.data(),row.size());
                if(!(mask&8)) encode(dst,erode(cut[0],crest[0],mask,0,y));
                if(!(mask&2)) encode(dst+4*15,erode(cut[15],crest[15],mask,15,y));
            }
        }
    }
}

inline void append(std::vector<uint8_t>& bytes,int w,int& h) {
    if (w!=width || h!=head || bytes.size()!=width*head*4u) return;
    bytes.resize(width*height*4u);
    for (int m=1; m<=31; ++m) {
        const bool animate=cycle(m)>=0;
        for (int f=0; f<(animate ? 8 : 3); ++f) {
            if (!animate && m!=31 && m!=28) {
                stamp(bytes,m,f);
                continue;
            }
            // Crust and ore change the entire vein at each junction.
            for (int mask=0; mask<16; ++mask) {
                if (mask&~keep(m)) continue;
                const int image=slot(m,f,mask);
                for (int y=0; y<size; ++y) for (int x=0; x<size; ++x) {
                    const Gem p=animate ? moving(m,f,mask,x,y) : m==28 ? solid(m,f,mask,x,y) :
                        erode(solid(m,f,mask,x,y),int(mix(uint32_t(m*139+f*331+x/2))%3u),mask,x,y);
                    encode(bytes.data()+pixelIndex(image,x,y),p);
                }
            }
        }
    }
    for (int i=0;i<glints;++i) {
        const bool vertical=(i>=12);
        for(int y=0;y<size;++y) for(int x=0;x<size;++x) {
            const auto p=ripple(i%6,(i%12)>=6,vertical ? y : x,vertical ? x : y);
            encode(bytes.data()+pixelIndex(sprites+i,x,y),p);
        }
    }
    for(int y=0;y<strip;++y) for(int x=0;x<width;++x) {
        const int i=(x-reflections)/size;
        const auto p=x<reflections ? skyGlass(x/64,x%64,y)
            : nimbus(i>=2,(i&1)!=0,x%size,y);
        encode(bytes.data()+4*((cutsEnd+y)*width+x),p);
    }
    h=height;
}

struct Face {
    int mask = 0;
    bool wet = false;
    bool open = false;
    bool unsupported = false;
    int contact = 0; // NESW direction of one visible water interface
    unsigned bank = 0;
};

constexpr unsigned priority(unsigned m) noexcept {
    return m==2 ? 7u : m==5 ? 6u : m==24 ? 5u : (m==26 || m==27) ? 4u :
           m==28 ? 3u : (m==13 || m==14 || m==16) ? 2u : 1u;
}

// A cut viewport edge is unknown and must not sprout a false bank or a
// glint. The supplied raster is the single source of contacts and wetness.
inline Face neighbors(const std::vector<int16_t>& ids,int c,int r,int w,int h,
                      unsigned material,unsigned fill=0) noexcept {
    const auto i=std::size_t(r)*std::size_t(w)+std::size_t(c);
    // Most of the raster is the interior of a broad natural patch.
    // The tag, sign and material decide homogeneous contact. Ignore
    // Prisma cut and contact bits, but preserve gaps over partial water.
    const auto stride=std::size_t(w);
    if (c>0 && c+1<w && r>0 && r+1<h && i+stride<ids.size()) {
        const auto* a=ids.data()+i;
        const unsigned tag=0x4000u|(material<<8);
        const unsigned below=uint16_t(a[stride]);
        const unsigned delta=(uint16_t(a[-1])^tag)|(uint16_t(a[1])^tag)|
                             (uint16_t(ids[i-stride])^tag)|(below^tag);
        if (!(delta&0xdf00u) && (material!=1 || (below&255u)>=254u || (below&255u)<240u))
            return {15,material==1,false,false};
    }
    Face face{};
    auto neighbor=[&](bool present, std::size_t at, int dir) {
        if (!present || at>=ids.size()) { face.mask|=dir; return; }
        const auto other=beds::unpack(ids[at]);
        const bool gap=dir==4 && other.fill && other.fill<15;
        if (other.material==1 && !gap) face.wet=true;
        // Only the water side emits contact geometry. A hot bank merely
        // borrows the lava pigment on its own already opaque rock quad.
        if (other.material==2 && natural(other) && (material==9 || material==19 || material==28))
            face.bank=2;
        if (other.material==material && !gap) { face.mask|=dir; return; }
        const bool air=other.tile<0 && other.material==0;
        if (dir==1) face.open=air;
        if (dir==4) face.unsupported=air || gap;
        if (material!=1 || air || gap || other.material==25) return;
        // A partial column has no physical contact across its ceiling.
        if (dir==1) {
            if (fill && fill<15) return;
            if (other.tile>=0) face.mask|=1; // no surface sparkle under a roof
        }
        // A single detail per wet tile. A thermal or ice interface wins
        // over ordinary surf when a pool corners against several banks.
        if (!face.contact || priority(other.material)>priority(face.bank)) {
            face.contact=dir;
            face.bank=other.material;
        }
    };
    neighbor(r>0,i-std::size_t(w),1);
    neighbor(c+1<w,i+1,2);
    neighbor(r+1<h,i+std::size_t(w),4);
    neighbor(c>0,i-1,8);
    return face;
}

// Each shared edge owns a single decision. Opposing ports match across
// the signed origin. A contact with another material closes the fissure.
inline int fissures(uint32_t x,uint32_t y,int mask) noexcept {
    const uint32_t addr=x*0x128511bdu + y*0x871358fbu;
    const auto join=[](uint32_t a) { return (mix(a)&7u)<3u; };
    const uint32_t vertical=addr+0x38495u;
    return mask & (int(join(addr)) | (int(join(vertical+0x128511bdu))<<1) |
        (int(join(addr+0x871358fbu))<<2) | (int(join(vertical))<<3));
}

inline int motif(const Clock& clock, int c, int r, int material, int mask) noexcept {
    const uint32_t wx=clock.left+uint32_t(c), wy=clock.top+uint32_t(r);
    int f;
    if (material==4 || material==18 || material==19) {
        f=bedding(wx,wy,material);
    } else if (cycle(material)<0) {
        const auto seed=[material](uint32_t x,uint32_t y) {
            return mix(x*0x128511bdu ^ y*0x871358fbu ^ uint32_t(material));
        };
        const auto hash=seed(wx,wy);
        if (material==28) mask=fissures(wx,wy,mask);
        const bool imprint=material==17 || material==21;
        if (imprint || material==8 || material==20) {
            // Adjacent scallops and chalk lenses read as object rows.
            // Cull against the raw candidates, independent of camera order.
            const bool rare=!(hash&7u) && (!imprint ||
                 ((seed(wx-1u,wy)&7u) && (seed(wx,wy-1u)&7u)));
            f=rare ? 2 : int((hash>>4)&1u);
        } else f=int(hash%3u);
    } else {
        // The crest remains aligned while its sheen passes along the run.
        // Scattered glints below the surface follow the frozen world clock.
        // Adjacent currents in each layer differ by 2-4 phases so a
        // buried flow never aligns as identical rows of clinker.
        const auto phase=material==2 ? (wx+wy)*3u+(mix(wy)&1u) :
            (mask&1) ? mix(wx*0x537de1bdu ^ wy*0x27599bu) : wx*3u;
        const unsigned period=material==2 ? ((mask&1) ? 15u : 9u) : 5u;
        f=int((clock.tick/period + phase)&7u);
    }
    return slot(material,f,mask);
}

// A continuous field of iron and mineral staining spans neighboring
// cuts. Integer wrapping keeps both sides of the world origin aligned.
struct Dye { float top,bottom; };
inline Dye stainPair(uint32_t x,uint32_t y) noexcept {
    const uint32_t gx=x>>2, gy=y>>2;
    // Both interpolation weights are exact quarters. Work in sixteenths
    // until the final normalization, sharing one vertical slope. Every
    // intermediate fits in a signed int, including negative slopes.
    const int t=int(x&3u), v=int(y&3u);
    auto row=[&](uint32_t r) {
        const int a=int(mix(gx*0x64a1fb15u ^ r*0x839a4253u)&255u);
        const int b=int(mix(((gx+1)&0x3fffffffu)*0x64a1fb15u ^ r*0x839a4253u)&255u);
        return a*4+(b-a)*t;
    };
    const int a=row(gy), delta=row((gy+1)&0x3fffffffu)-a;
    const int top=a*4+delta*v;
    return {packed.pigment[top],packed.pigment[top+delta]};
}

// A slow updraft of reflected fire follows the existing mineral bands.
// Sample both ends at their world vertices, including the signed origin.
// One period divides the 1440-tick clock. No fluid or heat simulation.
inline float kilnLight(uint32_t x,uint32_t y,uint32_t tick,float dye) noexcept {
    // 16-bit turns. The input is a validated field tick (<1440).
    // The fixed point step is 65536/240 = 4096/15.
    const uint32_t phase=((x*7u+y*17u)<<8) + tick*4096u/15u + uint32_t(dye*16384.f);
    const float ridge=1.f-float(std::abs(int(phase&65535u)-32768))/32768.f;
    return ridge*ridge*(3.f-2.f*ridge);
}

// Slowly refracted light traverses more than one tile. The surface and
// body share their boundary sample and the phase wraps at tick 1440.
inline float caustic(uint32_t x,uint32_t y,uint32_t tick) noexcept {
    const uint32_t phase=(x*5u+y*3u+tick/3u)&31u;
    const float distance=float(phase<16 ? phase : 32u-phase);
    return std::max(0.f,1.f-distance*.125f);
}

template<class Q>
void paint(Q& q,const Clock& clock,int c,int r,beds::Bed bed,Face face,
           float light,unsigned bounce) noexcept {
    const int m=int(bed.material);
    const bool mist=m==24 || m==25;
    const bool liquid=m==1 || m==26 || m==27;
    if (m==1 && !face.unsupported) face.mask|=4;
    if (m==2 && !face.open) face.mask|=1; // no meniscus under a sealed roof
    const float fraction=bed.fill ? bed.fill/15.f : 1.f;
    if (fraction<1.f) {
        face.mask &= ~1;
        q.y0=q.y1 - (q.y1-q.y0)*fraction;
    }
    // Without a valid private clock, use Prisma's world-stable variant.
    // Screen row/column must never determine the cut on legacy frames.
    const int image=clock.anchored ? motif(clock,c,r,m,face.mask)
        : slot(m,cycle(m)<0 ? std::max(0,bed.tile)%3 : 0,m==28 ? 0 : face.mask);
    const int row=image/cols;
    const auto& u=packed.u[image%cols];
    const auto& v=packed.v[row];
    q.flags=1u;
    q.u0=u.lo; q.v0=v.lo; q.u1=u.hi;
    // Keep an exact fractional crop for shallow puddles.
    q.v1=fraction<1.f ? (float(head+row*size)+size*fraction-.05f)/height : v.hi;
    const float t=m==2 ? 1.f : light;
    q.tr=t; q.tg=t; q.tb=t;
    q.br=t; q.bg=t; q.bb=t;
    q.ta=1.f; q.ba=1.f;
    if (clock.anchored && !mist && m!=2) {
        const auto xw=clock.left+uint32_t(c), yw=clock.top+uint32_t(r);
        const auto [a,b]=stainPair(xw,yw);
        if (liquid) {
            if (m==1) {
                const float upper=caustic(xw,yw,clock.tick);
                const float lower=caustic(xw,yw+1u,clock.tick);
                q.tg*=.87f+.13f*upper; q.tb*=.94f+.06f*upper;
                q.bg*=.87f+.13f*lower; q.bb*=.94f+.06f*lower;
            }
            q.tr*=.89f+.11f*a; q.tg*=.81f+.19f*a;
            q.br*=.89f+.11f*b; q.bg*=.81f+.19f*b;
        } else if (m==28 || face.bank==2) {
            // Keep glassy crust visibly solid. The lighter fractures
            // carry the warm shift. Water suppresses the reflected fire.
            const auto glaze=[&](uint32_t y,float dye,bool rim,float& red,float& g,float& blue) {
                const float wave=kilnLight(xw,y,clock.tick,dye);
                const float heat=face.wet ? 0.f : face.bank==2 ? .64f+.36f*wave : wave*.67f;
                red*=.78f+.22f*dye;
                g*=.88f+.12f*dye;
                red+=(1.f-red)*(.66f*heat+(rim?.21f:0.f));
                g+=(1.f-g)*(.44f*heat+(rim?.31f:0.f));
                blue*=1.f-.24f*heat;
            };
            glaze(yw,a,face.open,q.tr,q.tg,q.tb);
            glaze(yw+1u,b,false,q.br,q.bg,q.bb);
        } else if(m==4 || (m>=17 && m<=19) || m==21) {
            // Pool iron staining across several adjacent rock beds.
            // Warm ridges bleed to indigo hollows even at low light.
            q.tr*=.69f+.31f*a; q.tg*=.82f+.18f*a; q.tb*=1.f-.16f*a;
            q.br*=.69f+.31f*b; q.bg*=.82f+.18f*b; q.bb*=1.f-.16f*b;
        } else {
            q.tr*=.85f+.15f*a; q.tg*=.90f+.10f*a; q.tb*=1.f-.08f*a;
            q.br*=.85f+.15f*b; q.bg*=.90f+.10f*b; q.bb*=1.f-.08f*b;
        }
    }
    if (liquid) {
        // Only the exposed lip darkens into the column. Beginning a
        // fresh light-to-dark ramp on every row made open water striped.
        if(face.mask&1) { q.tr*=.74f; q.tg*=.90f; }
        q.br*=.74f; q.bg*=.90f;
    } else if (!mist && face.wet && m!=2) {
        q.tr*=.80f; q.tg*=.90f;
        q.br*=.68f; q.bg*=.78f; q.bb*=.88f;
    }
    if (m!=2) beds::reflect(q,bounce);
}

// Submit at most one translucent detail inside a real water cell. The
// same terrain page already holds the rotated cuts. Mirroring costs no
// extra sampler or shader code. A clipped fill crops the edge in place.
template<class Q>
void glint(Q& q,const Q& water,const Clock& clock,int c,int r,Face face,
           unsigned fill,float light) noexcept {
    const auto bank=face.bank;
    const bool vertical=face.contact==2 || face.contact==8;
    const bool bubble=bank==2 || bank==24;
    const uint32_t along=vertical ? clock.top+uint32_t(r) : clock.left+uint32_t(c);
    const int frame=clock.anchored ? int(((along%6u)*5u+clock.tick/6u)%6u) : 0;
    const int image=sprites+(vertical ? 12 : 0)+(bubble ? 6 : 0)+frame;
    const float x=float((image%cols)*size), y=float(head+(image/cols)*size);
    const float fraction=fill ? float(fill)/15.f : 1.f;
    q=water;
    q.u0=(x+.05f)/width; q.u1=(x+size-.05f)/width;
    const float crop=vertical ? size*(1.f-fraction) : 0.f;
    q.v0=(y+crop+.05f)/height; q.v1=(y+crop+size*fraction-.05f)/height;
    if (face.contact==2) std::swap(q.u0,q.u1);
    if (face.contact==4) std::swap(q.v0,q.v1);
    // Bright orange requires actual molten rock. Solid crust, ice and
    // oils have distinct reflections. Never emit a new vapor volume.
    const unsigned rgb=bank==2 ? 0xffac57 : bank==5 ? 0xc5faff :
        bank==24 ? 0xe1f8fc : bank==26 ? 0xb18cc7 : bank==27 ? 0xd3ee77 :
        bank==28 ? 0xc28784 : (bank==13 || bank==14 || bank==16) ? 0xb1c0a4 :
        bank==7 ? 0xd4ecce : 0x89c6ce;
    const float t=(bank==2 ? 1.f : light)/255.f;
    q.tr=q.br=t*float(rgb>>16);
    q.tg=q.bg=t*float((rgb>>8)&255u);
    q.tb=q.bb=t*float(rgb&255u);
}

} // namespace eidolith::lumen::strata
