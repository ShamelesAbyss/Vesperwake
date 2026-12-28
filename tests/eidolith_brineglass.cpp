// SPDX-License-Identifier: Apache-2.0
// Build as C++17 with -Iapp/src/main/cpp. Optional argument: output PPM.
#include "eidolith_wild.hpp"
#include <algorithm>
#include <array>
#include <cassert>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <limits>

namespace {
using namespace eidolith::lumen::brineglass;
using eidolith::lumen::drawWild;
struct Q {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
static_assert(sizeof(Q)==68 && kBudget<=96);
constexpr int kCols=32,kRows=54,kWater=8,kCenter=kCols/2,kTile=20;
using Frame=std::array<Q,kBudget+1>;
using Image=std::array<unsigned,kCols*kRows>;

Q command(int hand,unsigned tick,bool still,bool hooked,unsigned fill) {
    return {kCenter,kWater,kTile,float(tick),float(hooked),float(hand),0,0,
            float(!still),float(fill),0,0,0,0,0,8,8};
}

unsigned render(Frame& f,int hand,unsigned t,bool still,bool hooked,unsigned fill) {
    f.back().flags=0xabcde;
    const auto q=command(hand,t,still,hooked,fill);
    const unsigned n=drawWild(q,f.data(),kBudget,kCols,kRows);
    assert(n>0 && n<=kBudget && f.back().flags==0xabcde);
    Frame wrapped{};
    assert(draw(wrapped.data(),kBudget,kCols,kRows,kCenter,kWater,kTile,
                hand,t+240,still,hooked,fill)==n);
    assert(!std::memcmp(f.data(),wrapped.data(),n*sizeof(Q)));
    return n;
}

unsigned channel(float v) {
    assert(v>=0 && v<=1);
    return unsigned(v*255+.5f);
}
int snap(float v){return int(std::floor(v+.5f));}

Image raster(const Frame& f,unsigned n,unsigned fill,bool water=false) {
    const float depth=kTile*(1+fill/15.f);
    Image image{};
    // Illustrate the surface, line and bed in the sheet only. The native
    // command contributes the animal and bubbles, never the cast itself.
    if(water)for(int y=0;y<kRows;++y)for(int x=0;x<kCols;++x) {
        unsigned color=0;
        for(int k:{16,8,0}) {
            const int shallow=(0x4e668e>>k)&255,deep=(0x120f33>>k)&255;
            color|=unsigned((shallow*(kRows-y)+deep*y)/kRows)<<k;
        }
        if(y<kWater)color=0x211935;
        if(y==kWater)color=0x64bfc6;
        if(x==kCenter && y>=kWater && y<snap(kWater+.6f*depth))
            color=y%3?0xffd790:0xbc684d;
        if(y>=snap(kWater+depth))color=0x15122c;
        image[y*kCols+x]=color;
    }
    for(unsigned i=0;i<n;++i) {
        const auto& q=f[i];
        assert(!q.flags && !q.u0 && !q.v0 && !q.u1 && !q.v1);
        assert(q.x0>=kCenter-kTile/2 && q.x1<=kCenter+kTile/2 && q.x0<q.x1);
        assert(q.y0>=kWater && q.y1<=kWater+depth && q.y0<q.y1);
        assert(q.tr==q.br && q.tg==q.bg && q.tb==q.bb && q.ta==q.ba && q.ta>0);
        const auto color=channel(q.tr)<<16|channel(q.tg)<<8|channel(q.tb),a=channel(q.ta);
        for(int y=snap(q.y0);y<snap(q.y1);++y)for(int x=snap(q.x0);x<snap(q.x1);++x) {
            auto& pixel=image[y*kCols+x];
            if(!water)pixel=color|(a<<24);
            else {
                unsigned mixed=0;
                for(int k:{16,8,0})
                    mixed|=(((color>>k&255)*a+(pixel>>k&255)*(255-a)+127)/255)<<k;
                pixel=mixed;
            }
        }
    }
    return image;
}

void profile(const Image& image,bool hooked,unsigned fill) {
    const int base=snap(kWater+.60f*kTile*(1+fill/15.f))+(hooked?-1:1);
    auto at=[&](int x,int y){return image[(base+y)*kCols+kCenter+x];};
    // Fixed attachment ring and porthole. The eyes emerge from under
    // the rim and the paired nuggets sit in the raised claw.
    assert(at(-1,-10)==0xffffbe55 && at(0,-9)==0xff201a39);
    assert(at(-6,-5)==0xfff1fff5 && at(-5,-4)==0xff36f2d5);
    const int eye=hooked?-3:-2;
    assert(at(3,eye)==0xfff1fff5 && at(4,eye+1)==0xff201a39);
    assert(at(9,-8)==0xfffff4bf);
    assert((at(7,-13)==0xfffff4bf)==hooked && (at(4,-11)==0xfffff4bf)==hooked);
    if(hooked)assert(at(6,-10)==0xff201a39);
    const int lamp=hooked?4:6;
    assert(at(-9,lamp)==0xfff1fff5 && at(-8,lamp)==0xfff1fff5);
    const auto count=std::count_if(image.begin(),image.end(),[](unsigned p){return p!=0;});
    assert(count>150 && count<280);
}

void sweep() {
    unsigned peak[2]{},frames=0;
    for(unsigned fill=4;fill<=15;++fill)for(bool still:{false,true})for(bool hooked:{false,true}) {
        Frame first{};
        unsigned firstCount=0;
        bool moved=false;
        for(unsigned t=0;t<240;++t) {
            Frame east{},west{};
            const unsigned n=render(east,1,t,still,hooked,fill);
            assert(n==render(west,-1,t,still,hooked,fill));
            peak[hooked]=std::max(peak[hooked],n);
            if(!t) { first=east;firstCount=n; }
            moved|=firstCount!=n || std::memcmp(first.data(),east.data(),n*sizeof(Q))!=0;
            const auto a=raster(east,n,fill),b=raster(west,n,fill);
            for(int y=0;y<kRows;++y)for(int x=0;x<kCols;++x)
                assert(a[y*kCols+x]==b[y*kCols+kCols-1-x]);
            profile(a,hooked,fill);
            // One turn of the pearl cord. The lamp sinks one pixel
            // while the rigid rim remains on the chain.
            if(t==30) {
                const auto ref=raster(first,firstCount,fill);
                const int hook=snap(kWater+.6f*kTile*(1+fill/15.f))+(hooked?-1:1);
                const auto p=(hook+(hooked?3:5))*kCols+kCenter-9;
                assert(ref[p]==0xfff1fff5 && (a[p]==0xfff1fff5)==still);
            }
            frames+=4;
        }
        assert(moved!=still);
    }
    assert(peak[0]<peak[1] && peak[1]<=kBudget);
    std::printf("BRINEGLASS_PASS %u draws, peak %u peeking and %u hooked, budget %u\n",
                frames,peak[0],peak[1],kBudget);
}

void admission() {
    Frame f{},empty{};
    const auto q=command(1,47,false,true,4);
    assert(!drawWild<Q>(q,nullptr,kBudget,kCols,kRows));
    assert(!drawWild(q,f.data(),kBudget-1,kCols,kRows));
    for(auto field:{&Q::u0,&Q::v0,&Q::tr,&Q::y1,&Q::tg}) {
        auto bad=q;
        bad.*field=field==&Q::tg?4.5f:.5f;
        assert(!drawWild(bad,f.data(),kBudget,kCols,kRows));
    }
    for(float v:{3.f,16.f,240.f}) {
        auto bad=q;
        bad.tg=v;
        assert(!drawWild(bad,f.data(),kBudget,kCols,kRows));
    }
    for(float v:{-256.f,65537.f,std::numeric_limits<float>::quiet_NaN(),
                 std::numeric_limits<float>::infinity()}) {
        for(auto field:{&Q::x0,&Q::y0,&Q::x1,&Q::y1,&Q::u0,&Q::v0,&Q::tr,&Q::tg}) {
            auto bad=q;
            bad.*field=v;
            assert(!drawWild(bad,f.data(),kBudget,kCols,kRows));
        }
        assert(!drawWild(q,f.data(),kBudget,v,kRows) && !drawWild(q,f.data(),kBudget,kCols,v));
    }
    auto emit=[&](float x,float y,float tile,unsigned fill,int hand=1) {
        return draw(f.data(),kBudget,kCols,kRows,x,y,tile,hand,59,false,true,fill);
    };
    assert(!emit(-10,kWater,20,15) && !emit(kCols+10,kWater,20,15));
    assert(!emit(kCenter,-40,20,15) && !emit(kCenter,kRows,20,15));
    assert(!emit(kCenter,kWater,20,3) && !emit(kCenter,kWater,20,16));
    assert(!emit(kCenter,kWater,20,4,0));
    assert(!std::memcmp(f.data(),empty.data(),sizeof(f)));
    for(float pitch:{1.f,25.75f,2048.f})for(unsigned fill:{4u,15u}) {
        const auto n=emit(13.25f,1.5f,pitch,fill);
        assert(n);
        for(unsigned i=0;i<n;++i) {
            assert(f[i].x0>=13.25f-pitch/2 && f[i].x1<=13.25f+pitch/2);
            assert(f[i].y0>=1.5f && f[i].y1<=1.5f+pitch*(1+fill/15.f));
        }
    }
}

void sheet(const char* path) {
    // Left to right: shallow to full peeking, then full to shallow
    // hooked. The outermost panels freeze the animation clock.
    constexpr unsigned ticks[]={0,19,38,38,19,0},fills[]={4,9,15,15,9,4};
    std::array<Image,6> panels{};
    for(int i=0;i<6;++i) {
        Frame f{};
        const auto n=render(f,i<3?1:-1,ticks[i],!ticks[i],i>=3,fills[i]);
        panels[i]=raster(f,n,fills[i],true);
    }
    constexpr int scale=7;
    std::ofstream out(path,std::ios::binary);
    out<<"P6\n"<<kCols*6*scale<<' '<<kRows*scale<<"\n255\n";
    for(int y=0;y<kRows;++y)for(int i=0;i<scale;++i)for(const auto& image:panels)
        for(int x=0;x<kCols;++x)for(int j=0;j<scale;++j)for(int k:{16,8,0})
            out.put(char((image[y*kCols+x]>>k)&255));
    assert(out.good());
}
} // namespace

int main(int argc,char** argv) {
    admission();
    sweep();
    if(argc==2)sheet(argv[1]);
}
