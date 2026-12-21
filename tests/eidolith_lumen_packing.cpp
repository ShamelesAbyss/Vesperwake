// SPDX-License-Identifier: Apache-2.0
// Optional CPU packing benchmark. Compile this same file against the before
// and after headers (C++17, -O2, no fast-math) and run both with --bench.
// Compare digests on that same host/compiler. No Vulkan or Android timings.
#include "eidolith_strata.hpp"

#include <algorithm>
#include <array>
#include <cassert>
#include <chrono>
#include <cstdio>
#include <cstring>
#include <vector>

namespace rock=eidolith::lumen::strata;
namespace beds=eidolith::lumen::beds;
struct Quad {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
static_assert(sizeof(Quad)==68);

static rock::Dye reference(uint32_t x,uint32_t y) {
    const uint32_t gx=x>>2, gy=y>>2;
    const float t=float(x&3u)*.25f, v=float(y&3u)*.25f;
    auto row=[&](uint32_t r) {
        const auto a=rock::mix(gx*0x64a1fb15u ^ r*0x839a4253u);
        const auto b=rock::mix(((gx+1)&0x3fffffffu)*0x64a1fb15u ^ r*0x839a4253u);
        return (1.f-t)*float(a&255u)+t*float(b&255u);
    };
    const float a=row(gy), b=row((gy+1)&0x3fffffffu);
    return {(a*(1.f-v)+b*v)/255.f,(a*(.75f-v)+b*(.25f+v))/255.f};
}

static void parity() {
    for(unsigned i=0;i<131072;++i) {
        const auto x=i<4096 ? i%64-32 : rock::mix(i);
        const auto y=i<4096 ? i/64-32 : rock::mix(i+131072);
        const auto a=reference(x,y), b=rock::stainPair(x,y);
        assert(a.top==b.top && a.bottom==b.bottom);
    }
    std::array<bool,rock::sprites> seen{};
    unsigned tested=0;
    for(int m=1;m<=31;++m) for(int mask=0;mask<16;++mask) {
        const int frames=rock::cycle(m)<0 ? 3 : 8;
        for (int f=0;f<frames;++f) {
            const int target=rock::slot(m,f,mask);
            if(seen[target]) continue;
            rock::Clock clock{uint32_t(-417),uint32_t(-93),0};
            int c=0;
            for(int i=0;i<8192;++i) {
                if(frames==3) c=i; else clock.tick=unsigned(i)%1440u;
                if(rock::motif(clock,c,0,m,mask)==target) break;
            }
            const float x=float((target%rock::cols)*16);
            const float y=float(rock::head+(target/rock::cols)*16);
            Quad q{};
            q.y1=16;
            rock::paint(q,clock,c,0,{120,unsigned(m),false},{mask,false,!(mask&1),!(mask&4)},.72f,2);
            assert(q.u0==(x+.05f)/rock::width && q.u1==(x+16-.05f)/rock::width);
            assert(q.v0==(y+.05f)/rock::height && q.v1==(y+16-.05f)/rock::height);
            seen[target]=true;
            ++tested;
        }
    }
    assert(tested==rock::sprites);
    for(unsigned fill=1;fill<=15;++fill) for(unsigned t=0;t<40;++t) {
        const rock::Clock clock{0,0,t};
        const unsigned mask=fill<15 ? 14 : 15;
        const int image=rock::motif(clock,0,0,1,int(mask));
        const float y=float(rock::head+(image/rock::cols)*16);
        const float f=float(fill)/15.f;
        Quad q{};
        q.y1=15;
        rock::paint(q,clock,0,0,{-1,1,false,fill},{15},.88f,0);
        assert(q.v0==(y+.05f)/rock::height && q.v1==(y+16*f-.05f)/rock::height);
        assert(q.y0==15-15*f && q.y1==15);
    }
    std::printf("PACK_PASS 131072 dye pairs, %u motifs, 600 water crops\n",tested);
}

constexpr int w=66,h=46;
static unsigned pack(Quad* out,const std::vector<int16_t>& map,unsigned tick) {
    const rock::Clock clock{uint32_t(-15),uint32_t(-84),tick};
    unsigned n=0;
    for(int r=0;r<h;++r) for(int c=0;c<w;++c) {
        const auto bed=beds::unpack(map[c+r*w]);
        if(!rock::natural(bed)) continue;
        const auto face=rock::neighbors(map,c,r,w,h,bed.material,bed.fill);
        Quad q{};
        q.x0=float(16*c); q.x1=q.x0+16; q.y0=float(16*r); q.y1=q.y0+16;
        const float light=beds::shade(true,unsigned(c+r)&15u,.63f,face.mask!=15);
        rock::paint(q,clock,c,r,bed,face,light,unsigned(r&7));
        out[n++]=q;
        if(face.contact) rock::glint(out[n++],q,clock,c,r,face,bed.fill,light);
    }
    return n;
}

static void benchmark(int material) {
    std::vector<int16_t> map(w*h);
    std::vector<Quad> out(2*w*h);
    for(int i=0;i<w*h;++i) {
        const int m=material ? material : i/w<h/2+int(rock::mix(i%w)%5u) ? 1 : i/w>h*3/4 ? 4 : 7;
        map[i]=int16_t(0x4000|(m<<8)|(m==1 ? 255 : 120));
    }
    std::array<double,31> samples{};
    unsigned key=0,n=0;
    for(int run=-2;run<31;++run) {
        const auto t0=std::chrono::steady_clock::now();
        for(unsigned i=0;i<32;++i) {
            n=pack(out.data(),map,(i*37u+unsigned(run+2)*41u)%1440u);
            key=key*131u+unsigned(out[(i*31)%n].tb*12345678.f);
        }
        const auto took=std::chrono::steady_clock::now()-t0;
        if(run<0)continue;
        samples[run]=std::chrono::duration<double,std::micro>(took).count()/32;
        const auto* bytes=reinterpret_cast<const unsigned char*>(out.data());
        for(std::size_t j=0;j<n*sizeof(Quad);++j) key=(key^bytes[j])*16777619u;
    }
    std::sort(samples.begin(),samples.end());
    std::printf("PACK m=%d q=%u checksum=%08x p50=%.1fus p95=%.1fus\n",
                material,n,key,samples[15],samples[29]);
}

int main(int argc,char** argv) {
    parity();
    if(argc==2 && !std::strcmp(argv[1],"--bench"))
        for(int m : {28,0,4,1}) benchmark(m);
}
