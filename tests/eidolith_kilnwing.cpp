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
using namespace eidolith::lumen::kilnwing;
using eidolith::lumen::drawWild;
struct Q {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
static_assert(sizeof(Q)==68 && kBudget<=64);
constexpr int kCols=40,kRows=92,kFoot=84,kCenter=kCols/2;
using Frame=std::array<Q,kBudget+1>;
using Image=std::array<unsigned,kCols*kRows>;

Q command(int side,unsigned tick,bool still,bool rising) {
    return {kCenter,kFoot,16,float(tick),float(rising),float(side),0,0,float(!still),0,0,0,0,0,0,7,8};
}

unsigned render(Frame& f,int side,unsigned t,bool still,bool rising) {
    f.back().flags=0xabcde;
    const unsigned n=drawWild(command(side,t,still,rising),f.data(),kBudget,kCols,kRows);
    assert(n>0 && n<=kBudget && f.back().flags==0xabcde);
    Frame wrapped{};
    assert(draw(wrapped.data(),kBudget,kCols,kRows,kCenter,kFoot,16,side,t+240,still,rising)==n);
    assert(!std::memcmp(f.data(),wrapped.data(),n*sizeof(Q)));
    return n;
}

unsigned channel(float a) {
    assert(a>=0 && a<=1);
    return unsigned(a*255+.5f);
}
unsigned rgb(const Q& q) {
    return (channel(q.tr)<<16)|(channel(q.tg)<<8)|channel(q.tb);
}

Image raster(const Frame& f,unsigned n,int wall=0) {
    Image pixels{};
    // The contact sheet uses plain silhouettes for wall clearance.
    // Gameplay supplies the actual tiles and hero above this layer.
    if(wall)for(int y=0;y<kRows;++y)for(int x=0;x<kCols;++x) {
        unsigned color=0;
        for(int k:{16,8,0}) {
            const int sky=(0x855680>>k)&255,base=(0x162548>>k)&255;
            color|=unsigned((sky*(kRows-y)+base*y)/kRows)<<k;
        }
        const int dx=wall>0?x-kCenter:kCenter-1-x;
        const int top=kFoot-16*std::abs(wall);
        if(dx>=8 && y>=top)color=y==top?0x534673:0x211f3f;
        if(y>=kFoot && dx<8)color=dx>=-8 && y==kFoot?0x69d1fa:0x151731;
        pixels[y*kCols+x]=color;
    }
    for(unsigned i=0;i<n;++i) {
        const auto& q=f[i];
        assert(!q.flags && !q.u0 && !q.v0 && !q.u1 && !q.v1);
        assert(q.x0>=kCenter-8 && q.x1<=kCenter+8 && q.x0<q.x1);
        assert(q.y0>=kFoot-64 && q.y1<=kFoot && q.y0<q.y1);
        for(float v:{q.x0,q.x1,q.y0,q.y1})assert(v==std::floor(v));
        assert(q.tr==q.br && q.tg==q.bg && q.tb==q.bb && q.ta==q.ba && q.ta>0);
        const auto color=rgb(q),a=channel(q.ta);
        for(int y=int(q.y0);y<int(q.y1);++y)for(int x=int(q.x0);x<int(q.x1);++x) {
            auto& pixel=pixels[y*kCols+x];
            if(!wall)pixel=color|(a<<24);
            else {
                unsigned mixed=0;
                for(int k:{16,8,0})
                    mixed|=(((color>>k&255)*a+(pixel>>k&255)*(255-a)+127)/255)<<k;
                pixel=mixed;
            }
        }
    }
    return pixels;
}

int profile(const Image& art,bool rising) {
    auto at=[&](int x,int up){return art[(kFoot-1-up)*kCols+kCenter+x];};
    for(int x=-8;x<8;++x)assert(at(x,0)==0xff361e39);
    assert(at(0,2)==0xffe4ffff && (at(1,8)&0xffffff)==0xe4ffff);
    const auto count=std::count_if(art.begin(),art.end(),[](unsigned p){return p!=0;});
    assert(count>=155 && count<=193);
    // Find the eye on the wall side, then check the beak, ice throat,
    // forked tail and height of the outer flight feather relative to it.
    int eye=0;
    for(int i=40;i<60;++i)if(at(4,i)==0xff361e39)eye=i;
    assert(eye>=(rising?54:44) && eye<=(rising?58:48));
    assert(at(6,eye-1)==0xffffcd66 && !at(7,eye-1) && at(2,eye-4)==0xff71dcff);
    assert(at(-7,eye-12)==0xffe4ffff && at(-2,eye-10)==0xff71dcff);
    int tip=0;
    for(int i=eye;i<64;++i)if(at(-8,i)==0xffe4ffff)tip=i;
    assert(tip-eye>=(rising?3:1) && tip-eye<=(rising?5:3));
    return eye;
}

void sweep() {
    unsigned peak=0,frames=0;
    for(bool still:{false,true}) {
        Image first[2]{};
        bool moved[2]{};
        for(unsigned t=0;t<240;++t) {
            int idleEye=0;
            for(bool rising:{false,true}) {
                Frame east{},west{};
                const auto n=render(east,1,t,still,rising);
                assert(n==render(west,-1,t,still,rising));
                peak=std::max(peak,n);
                const auto a=raster(east,n),b=raster(west,n);
                for(int y=0;y<kRows;++y)for(int x=0;x<kCols;++x)
                    assert(a[y*kCols+x]==b[y*kCols+kCols-1-x]);
                const int eye=profile(a,rising);
                if(!rising)idleEye=eye;
                else assert(eye==idleEye+10);
                if(!t)first[rising]=a;
                moved[rising]|=first[rising]!=a;
                // A spark that starts at the foot advances twelve pixels
                // and drifts one pixel toward the wall in 24 ticks.
                if(t==24 && !still) {
                    assert(east[0].x0==kCenter-6 && east[0].y1==kFoot-15);
                    assert(rgb(east[0])==0xffcd66 && east[1].ta<east[0].ta);
                    assert(east[1].x0==kCenter-7 && east[1].y1==kFoot-12);
                }
                assert(n==62 || n==64);
                frames+=4;
            }
        }
        assert(moved[0]!=still && moved[1]!=still);
    }
    assert(peak==kBudget);
    std::printf("KILNWING_PASS %u frames, peak %u/%u quads\n",frames,peak,kBudget);
}

void admission() {
    Frame f{},empty{};
    const auto q=command(1,47,false,true);
    assert(!drawWild<Q>(q,nullptr,kBudget,kCols,kRows));
    assert(!drawWild(q,f.data(),kBudget-1,kCols,kRows));
    assert(!draw(f.data(),kBudget,kCols,kRows,kCenter,kFoot,16,0,0,false,true));
    for(auto field:{&Q::u0,&Q::v0,&Q::tr,&Q::y1}) {
        auto bad=q;
        bad.*field=.5f;
        assert(!drawWild(bad,f.data(),kBudget,kCols,kRows));
    }
    for(float v:{-256.f,65537.f,std::numeric_limits<float>::quiet_NaN(),
                 std::numeric_limits<float>::infinity()}) {
        for(auto field:{&Q::x0,&Q::y0,&Q::x1,&Q::y1,&Q::u0,&Q::v0,&Q::tr}) {
            auto bad=q;
            bad.*field=v;
            assert(!drawWild(bad,f.data(),kBudget,kCols,kRows));
        }
        assert(!drawWild(q,f.data(),kBudget,v,kRows) && !drawWild(q,f.data(),kBudget,kCols,v));
    }
    auto emit=[&](float x,float y,float tile) {
        return draw(f.data(),kBudget,kCols,kRows,x,y,tile,-1,0,false,true);
    };
    assert(!emit(-8,kFoot,16) && !emit(kCols+8,kFoot,16));
    assert(!emit(kCenter,0,16) && !emit(kCenter,kRows+64,16));
    assert(!std::memcmp(f.data(),empty.data(),sizeof(f)));
    const auto n=emit(23.25f,112.5f,25.75f);
    assert(n);
    for(unsigned i=0;i<n;++i) {
        assert(f[i].x0>=23.25f-25.75f/2 && f[i].x1<=23.25f+25.75f/2);
        assert(f[i].y0>=112.5f-4*25.75f && f[i].y1<=112.5f);
    }
}

void sheet(const char* path) {
    // Idle faces east, rising faces west. Outer panels freeze the clock.
    constexpr int ticks[]={0,20,40,40,20,0},walls[]={3,4,5,-5,-4,-3};
    std::array<Image,6> panels{};
    for(int i=0;i<6;++i) {
        Frame f{};
        const auto n=render(f,i<3?1:-1,ticks[i],!ticks[i],i>=3);
        panels[i]=raster(f,n,walls[i]);
    }
    constexpr int scale=5;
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
