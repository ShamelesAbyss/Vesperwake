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
using namespace eidolith::lumen::cloudbreak;
struct Q {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
static_assert(sizeof(Q)==68 && kBudget<=64);
using Frame=std::array<Q,kBudget+1>;
constexpr int kCols=36,kRows=80,kFoot=72;
using Image=std::array<unsigned,kCols*kRows>;

Image raster(const Frame& f,unsigned n,bool dusk=false) {
    Image image{};
    if(dusk)for(int y=0;y<kRows;++y) {
        unsigned bg=0;
        for(int k:{16,8,0}) {
            const int high=(0x89658a>>k)&255,low=(0x26365d>>k)&255;
            bg|=unsigned((high*(kRows-y)+low*y)/kRows)<<k;
        }
        std::fill_n(image.begin()+y*kCols,kCols,bg);
    }
    unsigned keys=0;
    for(unsigned i=0;i<n;++i) {
        const auto& q=f[i];
        assert(!q.flags && !q.u0 && !q.v0 && !q.u1 && !q.v1);
        assert(q.x0>=0 && q.x1<=kCols && q.x1>q.x0);
        assert(q.y0>=kFoot-64 && q.y1<=kFoot && q.y1>q.y0);
        if(q.y1>kFoot-48)assert(q.x0>=kCols/2-8 && q.x1<=kCols/2+8);
        assert(q.tr==q.br && q.tg==q.bg && q.tb==q.bb && q.ta==q.ba && q.ta>0);
        auto channel=[](float c){assert(c>=0 && c<=1);return unsigned(c*255.f+.5f);};
        const auto rgb=channel(q.tr)<<16|channel(q.tg)<<8|channel(q.tb);
        keys+=rgb==0xb35b32;
        const auto a=channel(q.ta);
        for(int y=int(q.y0);y<int(q.y1);++y)for(int x=int(q.x0);x<int(q.x1);++x) {
            auto& pixel=image[y*kCols+x];
            if(!dusk)pixel=rgb|(a<<24);
            else {
                // Painter order, including a seed passing over a ribbon.
                unsigned mixed=0;
                for(int k:{16,8,0})
                    mixed|=((a*((rgb>>k)&255)+(255-a)*((pixel>>k)&255)+127)/255)<<k;
                pixel=mixed;
            }
        }
    }
    assert(keys>=3 && keys<=6);
    return image;
}

unsigned render(Frame& f,int side,unsigned t,bool still,bool riding) {
    f.back().flags=0xabcde;
    const unsigned n=draw(f.data(),kBudget,kCols,kRows,kCols/2,kFoot,16,side,t,still,riding);
    assert(n>0 && n<=kBudget && f.back().flags==0xabcde);
    return n;
}

void sweep() {
    Frame f{},reflected{},bright{},again{},route{};
    unsigned peak=0,frames=0;
    for(bool still:{false,true}) {
        Image first{};
        bool moved=false;
        for(unsigned t=0;t<240;++t) {
            const unsigned n=render(f,1,t,still,false);
            const auto west=render(reflected,-1,t,still,false);
            const auto lit=render(bright,1,t,still,true);
            const auto wrapped=render(again,1,t+240,still,false);
            assert(west==n && lit==n && wrapped==n);
            assert(!std::memcmp(f.data(),again.data(),n*sizeof(Q)));
            // WLD1 revision 5 is exactly one projected current.
            Q desc{kCols/2,kFoot,16,float(t),0,-1,0,0,still?0.f:1.f,0,0,0,0,0,0,5,8};
            auto command=[&](const Frame& expected) {
                const auto count=eidolith::lumen::drawWild(desc,route.data(),kBudget,kCols,kRows);
                assert(count==n && !std::memcmp(route.data(),expected.data(),n*sizeof(Q)));
            };
            command(reflected);
            desc.u0=1; desc.v0=1;
            command(bright);
            peak=std::max(n,peak);
            const auto a=raster(f,n),b=raster(reflected,n);
            if(!t)first=a;
            moved|=a!=first;
            // Each nut should have risen five pixels after ten ticks,
            // independently of its rotating sail or a change in opacity.
            if(t==10 && !still) {
                for(int y=5;y<kRows;++y)for(int x=0;x<kCols;++x) {
                    auto nut=[](unsigned pixel){return (pixel&0xffffff)==0xb35b32;};
                    if(!nut(first[y*kCols+x]))continue;
                    auto row=a.begin()+(y-5)*kCols;
                    assert(std::any_of(row,row+kCols,nut));
                }
            }
            unsigned pixels=0;
            for(int y=0;y<kRows;++y)for(int x=0;x<kCols;++x) {
                assert(a[y*kCols+x]==b[y*kCols+kCols-1-x]);
                if(a[y*kCols+x])++pixels;
            }
            // Occupancy brightens the same current, preserving every gap.
            float gain=0;
            for(unsigned j=0;j<n;++j) {
                const auto& p=f[j];const auto& q=bright[j];
                assert(p.x0==q.x0 && p.x1==q.x1 && p.y0==q.y0 && p.y1==q.y1);
                assert(q.ta>=p.ta);
                gain+=q.ta-p.ta;
            }
            assert(gain>2 && pixels>60 && pixels<136);
            assert(a[(kFoot-62)*kCols+kCols/2+3]); // curl points up the shoulder
            frames+=6;
        }
        assert(moved!=still);
    }
    std::printf("CLOUDBREAK_PASS %u frames, peak %u/%u quads\n",frames,peak,kBudget);
}

void admission() {
    Frame f{},blank{};
    auto emit=[&](float x,float y,float tile) {
        return draw(f.data(),kBudget,kCols,kRows,x,y,tile,1,32,false,false);
    };
    assert(!draw<Q>(nullptr,kBudget,kCols,kRows,24,72,16,-1,0,false,false));
    assert(!draw(f.data(),kBudget-1,kCols,kRows,24,72,16,-1,0,false,false));
    assert(!draw(f.data(),kBudget,kCols,kRows,24,72,16,0,0,false,false));
    for(float v:{-256.f,4096.f,std::numeric_limits<float>::quiet_NaN(),
                 std::numeric_limits<float>::infinity()})
        assert(!emit(v,72,16) && !emit(24,v,16) && !emit(24,72,v));
    for(auto field:{&Q::u0,&Q::v0,&Q::y1,&Q::tr}) {
        Q q{kCols/2,kFoot,16,32,0,1,0,0,1,0,0,0,0,0,0,5,8};
        q.*field=.5f;
        assert(!eidolith::lumen::drawWild(q,f.data(),kBudget,kCols,kRows));
    }
    assert(!std::memcmp(f.data(),blank.data(),sizeof(f)));
    const auto n=emit(23.25f,112.5f,25.75f); // foot below the frame, lip in view
    assert(n);
    for(unsigned i=0;i<n;++i)assert(f[i].y0>=112.5f-4*25.75f && f[i].y1<=112.5f);
}

void sheet(const char* path) {
    // Three moments at the same shoulder. The reverse side shows the
    // same phases under a glider. Outer frames use reduced motion.
    constexpr int ticks[]={0,20,40,40,20,0};
    std::array<Image,6> row{};
    for(int i=0;i<6;++i) {
        Frame f{};
        const auto n=render(f,i<3?1:-1,ticks[i],!ticks[i],i>=3);
        row[i]=raster(f,n,true);
    }
    constexpr int scale=5;
    std::ofstream out(path,std::ios::binary);
    out<<"P6\n"<<kCols*6*scale<<' '<<kRows*scale<<"\n255\n";
    for(int y=0;y<kRows;++y)for(int i=0;i<scale;++i)for(const auto& image:row)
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
