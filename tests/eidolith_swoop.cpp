// SPDX-License-Identifier: Apache-2.0
// C++17 with -Iapp/src/main/cpp. Optional argument: output gallery PPM.
#include "eidolith_wild.hpp"
#include <array>
#include <cassert>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <limits>

namespace {
using namespace eidolith::lumen::swoop;
struct Q {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
static_assert(sizeof(Q)==68 && kBudget<=80);
using Frame=std::array<Q,kBudget+1>;
constexpr int kCols=70,kRows=50,kFoot=42;
using Image=std::array<unsigned,kCols*kRows>;

Image raster(const Frame& frame,unsigned count,bool impact) {
    Image image{};
    for(int y=0;y<kRows;++y) {
        unsigned bg=0;
        for(int k:{16,8,0}) {
            const int high=(0x28214c>>k)&255,low=(0x855877>>k)&255;
            bg|=unsigned((high*(kRows-y)+low*y)/kRows)<<k;
        }
        if(impact && y>=kFoot)bg=0x332d54;
        std::fill_n(image.begin()+y*kCols,kCols,bg);
    }
    for(unsigned i=0;i<count;++i) {
        const auto& q=frame[i];
        assert(!q.flags && !q.u0 && !q.v0 && !q.u1 && !q.v1);
        assert(q.x0>=kCols/2-32 && q.x1<=kCols/2+32 && q.x1>q.x0);
        assert(q.y0>=0 && q.y1<=kFoot+(impact?0:3) && q.y1>q.y0);
        assert(q.tr==q.br && q.tg==q.bg && q.tb==q.bb && q.ta==q.ba && q.ta>0);
        auto channel=[](float c){assert(c>=0 && c<=1);return unsigned(c*255.f+.5f);};
        const auto rgb=channel(q.tr)<<16|channel(q.tg)<<8|channel(q.tb);
        const auto a=channel(q.ta);
        for(int y=int(q.y0);y<int(q.y1);++y)for(int x=int(q.x0);x<int(q.x1);++x) {
            auto& pixel=image[y*kCols+x];
            unsigned mixed=0;
            for(int k:{16,8,0})
                mixed|=((a*((rgb>>k)&255)+(255-a)*((pixel>>k)&255)+127)/255)<<k;
            pixel=mixed;
        }
    }
    return image;
}

unsigned emit(Frame& f,int facing,unsigned phase,bool impact,bool animate=true) {
    f.back().flags=0xabcde;
    unsigned n=draw(f.data(),kBudget,kCols,kRows,kCols/2,kFoot,16,phase,facing,impact,animate);
    Frame tape{};
    Q cmd{};
    cmd.x0=kCols/2;cmd.y0=kFoot;cmd.x1=16;cmd.y1=float(phase);
    cmd.u0=float(impact);cmd.v0=float(facing);cmd.tr=float(animate);cmd.ba=6;
    assert(eidolith::lumen::drawWild(cmd,tape.data(),kBudget,kCols,kRows)==n);
    assert(!std::memcmp(f.data(),tape.data(),n*sizeof(Q)));
    cmd.y1=18;
    assert(!eidolith::lumen::drawWild(cmd,tape.data(),kBudget,kCols,kRows));
    assert(n && n<=kBudget && f.back().flags==0xabcde);
    return n;
}

void sweep() {
    Frame right{},left{},first{};
    unsigned peak=0,frames=0;
    for(bool impact:{false,true})for(bool animate:{false,true}) {
        const unsigned start=emit(first,1,0,impact,animate);
        bool changed=false;
        for(unsigned t=0;t<18;++t) {
            const unsigned n=emit(right,1,t,impact,animate);
            const unsigned mirrored=emit(left,-1,t,impact,animate);
            assert(mirrored==n);
            peak=std::max(peak,n);
            auto a=raster(right,n,impact),b=raster(left,n,impact);
            for(int y=0;y<kRows;++y)for(int x=0;x<kCols;++x)
                assert(a[y*kCols+x]==b[y*kCols+kCols-1-x]);
            changed|=n!=start || std::memcmp(first.data(),right.data(),n*sizeof(Q))!=0;
            int low=0;
            for(unsigned i=0;i<n;++i)low=std::max(low,int(right[i].y1)-kFoot);
            if(impact)assert(right[0].y1==kFoot && !low);
            else if(t>=8)assert(low==3);
            frames+=2;
        }
        assert(changed==animate);
    }
    std::printf("SWOOP_PASS %u frames, peak %u/%u quads\n",frames,peak,kBudget);
}

void admission() {
    Frame f{},blank{};
    auto attempt=[&](float x,float y,float tile) {
        return draw(f.data(),kBudget,kCols,kRows,x,y,tile,7,1,true,true);
    };
    assert(!draw<Q>(nullptr,kBudget,kCols,kRows,32,42,16,0,1,false,true));
    assert(!draw(f.data(),kBudget-1,kCols,kRows,32,42,16,9,1,false,true));
    assert(!draw(f.data(),kBudget,kCols,kRows,32,42,16,9,0,false,true));
    assert(!draw(f.data(),kBudget,kCols,kRows,32,42,16,18,1,true,true));
    for(float v:{-256.f,4096.f,std::numeric_limits<float>::quiet_NaN(),
                 std::numeric_limits<float>::infinity()})
        assert(!attempt(v,42,16) && !attempt(32,v,16) && !attempt(32,42,v));
    assert(!std::memcmp(f.data(),blank.data(),sizeof(f)));
    const auto n=attempt(33.5f,65.25f,21.75f);
    assert(n);
    for(unsigned i=0;i<n;++i)assert(f[i].y1<=65.25f);
}

void sheet(const char* path) {
    constexpr int scale=4;
    std::ofstream out(path,std::ios::binary);
    out<<"P6\n"<<kCols*4*scale<<' '<<kRows*2*scale<<"\n255\n";
    for(bool impact:{false,true}) {
        std::array<Image,4> row{};
        unsigned col=0;
        for(unsigned phase:{0u,4u,9u,14u}) {
            Frame f{};
            const auto n=emit(f,1,phase,impact);
            row[col++]=raster(f,n,impact);
        }
        for(int y=0;y<kRows;++y)for(int i=0;i<scale;++i)for(const auto& image:row)
            for(int x=0;x<kCols;++x)for(int j=0;j<scale;++j)for(int k:{16,8,0})
                out.put(char((image[y*kCols+x]>>k)&255));
    }
    assert(out.good());
}
} // namespace

int main(int argc,char** argv) {
    admission();
    sweep();
    if(argc==2)sheet(argv[1]);
}
