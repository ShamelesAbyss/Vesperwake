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
constexpr int height=head+((sprites+cols-1)/cols)*size;
static_assert((height-head)*width*4 <= 1536*1024);

constexpr int slot(int m, int frame, int mask) noexcept {
    const int face=keep(m)==11 ? (mask&3)|((mask&8)>>1) : mask&keep(m);
    return page[m]+frame*count(m)+face;
}
constexpr bool natural(beds::Bed b) noexcept {
    if (!b.material || b.material>31) return false;
    const bool passable=b.material==1 || (b.material>=24 && b.material<=27);
    if (passable) return b.tile<0;
    return b.tile>=0 && b.tile<240 && (b.tile<144 || b.tile>=192);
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
        case 4: case 9: case 10: case 17: case 18: case 19: case 28: case 31: {
            // Basalt columns, laminated shale, chalk and obsidian fracture
            // differently. Bedrock keeps the cross-course and iron seams.
            int crack = fault;
            if (m==10) crack=(y + (x/8)*2 + f)%5;
            if (m==18) crack=lamina%4;
            if (m==19) crack=(x+y/9+f)%6;
            if (m==9 && (fleck==8 || fleck==9)) c = lift(c,24);
            if (m==17 && pepper<8) c = lift(c,27);
            if (!crack) c = lift(c,-35);
            else if (crack==1) c = lift(c,22);
            if ((m==4 || m==17 || m==19) && y<9 && (x-y+16+f*2)%13==2) c=lift(c,-24);
            if (m==28 && (crack==0 || lamina==1)) c=pepper<32 ? 0xec7341 : 0xb84434;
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
            c=lift(c,slant<3 ? 24 : -7);
            if (m==5) {
                if (fault==2 || (fleck==3 && x<9)) c=0xd3fff7;
                else if (fault==3) c=0x4e90ba;
                if (fleck==10) c=lift(c,31);
            } else if (m==30) {
                const int ring=(x-7)*(x-7)+(y-8)*(y-8);
                if (ring>=10 && ring<19) c=0xef9532;
                if (ring<9) c=0xffd261;
                if (pepper==5) c=0xffef99;
            } else {
                const int facet=std::abs(x-4-3*f)*2+std::abs(y-7);
                if (facet<8) c = x<4+3*f ? (m==8 ? 0xb7abf8 : 0x6fd6da)
                                           : (m==8 ? 0x8872de : 0x2a8baa);
                if (facet==7 || (slant==2 && y<4)) c=m==8 ? 0xe0ccff : 0xd3fff3;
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
        case 21: { // whorled shell fragments and pale grit
            const int dx=x-(5+f*3), dy=y-(6+f);
            const int d=dx*dx+dy*dy;
            if (d<21) c=0xdcae8c;
            if (d<10) c=0x965f56;
            if ((d<=4 && dy<=0) || (d>=13 && d<=20 && dx<dy+2) ||
                (x<4 && y==12-x/2) || (x>10 && y==14)) c=0xffe6b1;
            if (pepper<8) c=lift(c,31);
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
        unsigned c=0xa33333;
        if (vein<9) c=0xde4927;
        if (vein<4 || foam==0) c=0xff9026;
        if (vein==1 || (!(mask&1) && y<=wave/2)) c=0xffe084;
        if ((vein+3*flow)%13==0 && y>5) c=0x763040;
        return {c};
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
    if (breaker || (lip && foam<7)) return {0xd3fffc,236u};
    if (lip) return {0x77e3e4,228u};
    if (bank && (foam<4 || flow<2)) return {0x9de2dc,187u};
    if (surface && y<5) return {lift(0x3199b7,wave*10),146u};
    if (thread) return {surface ? 0x61cbceu : 0x3d9eafu,142u};
    return {lift(surface ? 0x226f9bu : 0x184977u,wave*4),surface ? 138u : 162u};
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
            if (!animate && m!=31) {
                stamp(bytes,m,f);
                continue;
            }
            // Ore changes the entire vein at every junction.
            for (int mask=0; mask<16; ++mask) {
                if (mask&~keep(m)) continue;
                const int image=slot(m,f,mask);
                for (int y=0; y<size; ++y) for (int x=0; x<size; ++x) {
                    const Gem p=animate ? moving(m,f,mask,x,y) :
                        erode(solid(m,f,mask,x,y),int(mix(uint32_t(m*139+f*331+x/2))%3u),mask,x,y);
                    encode(bytes.data()+pixelIndex(image,x,y),p);
                }
            }
        }
    }
    h=height;
}

struct Face {
    int mask = 0;
    bool wet = false;
    bool open = false;
    bool unsupported = false;
};

// A cut viewport edge is unknown and must not sprout a false bank or a
// glint. The supplied raster is the single source of contacts and wetness.
inline Face neighbors(const std::vector<int16_t>& ids,int c,int r,int w,int h,
                      unsigned material) noexcept {
    const auto i=std::size_t(r)*std::size_t(w)+std::size_t(c);
    Face face{};
    auto neighbor=[&](bool present, std::size_t at, int dir) {
        if (!present || at>=ids.size()) { face.mask|=dir; return; }
        const auto other=beds::unpack(ids[at]);
        if (other.material==material) face.mask|=dir;
        if (other.material==1 && (dir!=4 || !other.fill || other.fill==15)) face.wet=true;
        if (dir==1) face.open=other.tile<0 && other.material==0;
        if (dir==4) face.unsupported=other.tile<0 && other.material==0;
    };
    neighbor(r>0,i-std::size_t(w),1);
    neighbor(c+1<w,i+1,2);
    neighbor(r+1<h,i+std::size_t(w),4);
    neighbor(c>0,i-1,8);
    return face;
}

inline int motif(const Clock& clock, int c, int r, int material, int mask) noexcept {
    const uint32_t wx=clock.left+uint32_t(c), wy=clock.top+uint32_t(r);
    int f;
    if (cycle(material)<0) {
        f=int(mix(wx*0x128511bdu ^ wy*0x871358fbu ^ uint32_t(material))%3u);
    } else {
        // Keep crests synchronized across each row. Stagger the reflected
        // caustics below the lip. A zero or frozen clock cannot free-run.
        const auto phase=(mask&1) ? mix(wx*0x537de1bdu ^ wy*0x27599bu) : 0u;
        f=int((clock.tick/5u + phase)&7u);
    }
    return slot(material,f,mask);
}

template<class Q>
void paint(Q& q,const Clock& clock,int c,int r,beds::Bed bed,Face face,
           float light,unsigned bounce) noexcept {
    const int m=int(bed.material);
    const bool mist=m==24 || m==25;
    const bool liquid=m==1 || m==26 || m==27;
    if (m==1 && !face.unsupported) face.mask|=4;
    const float fraction=bed.fill ? bed.fill/15.f : 1.f;
    if (fraction<1.f) {
        face.mask &= ~1;
        q.y0=q.y1 - (q.y1-q.y0)*fraction;
    }
    // Without a valid private clock, use Prisma's world-stable variant.
    // Screen row/column must never determine the cut on legacy frames.
    const int image=clock.anchored ? motif(clock,c,r,m,face.mask)
        : slot(m,cycle(m)<0 ? std::max(0,bed.tile)%3 : 0,face.mask);
    const float x=float((image%cols)*size), y=float(head+(image/cols)*size);
    // The atlas has nearest filtering and no mipmaps. Bias inward so a
    // degenerate subpixel cap cannot pull a texel from an adjacent frame.
    q.flags=1u;
    q.u0=(x+.05f)/width; q.v0=(y+.05f)/height;
    q.u1=(x+size-.05f)/width;
    // Clip a shallow puddle at its true depth instead of shrinking a full
    // tile until the foam line is smaller than a single display pixel.
    q.v1=(y+size*fraction-.05f)/height;
    const float t=m==2 ? 1.f : light;
    q.tr=t; q.tg=t; q.tb=t;
    q.br=t; q.bg=t; q.bb=t;
    q.ta=1.f; q.ba=1.f;
    if (liquid) {
        q.br*=.74f; q.bg*=.90f;
    } else if (!mist && face.wet && m!=2) {
        q.tr*=.80f; q.tg*=.90f;
        q.br*=.68f; q.bg*=.78f; q.bb*=.88f;
    }
    if (m!=2) beds::reflect(q,bounce);
}

} // namespace eidolith::lumen::strata
