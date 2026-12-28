// SPDX-License-Identifier: Apache-2.0
// Build as C++17 with -Iapp/src/main/cpp. Pass a PPM path to save the native art plate.
#include "eidolith_wild.hpp"
#include <algorithm>
#include <array>
#include <cassert>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <limits>

namespace {
using eidolith::lumen::drawWild;
using eidolith::lumen::whalefall::draw;
using eidolith::lumen::whalefall::kBudget;
using eidolith::lumen::whalefall::kGlow;

struct Q {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
static_assert(sizeof(Q)==68 && kBudget==224 && kGlow==16 && kBudget<=eidolith::lumen::kReedBudget);
constexpr int kTile=12,kCols=11*kTile,kRows=11*kTile+6,kFloor=kRows-kTile;
using Frame=std::array<Q,kBudget+2>;
using Image=std::array<unsigned,kCols*kRows>;

// The skull is the origin. The room extends 3.5 tiles behind and 6.5 ahead.
Q command(int stage,int side,unsigned phase,bool reduced,bool glow) {
    return {float(kCols/2-side*18),kFloor,kTile,float(phase),float(stage),float(side),0,0,
            float(!reduced),0,0,0,0,0,0,glow?13.f:12.f,eidolith::lumen::kWildCommand};
}

void admission(bool glow) {
    const unsigned budget=glow?kGlow:kBudget;
    const Q q=command(2,1,53,false,glow);
    Frame empty{};
    std::memset(empty.data(),0x5a,sizeof(empty));
    Frame f=empty;
    auto reject=[&](const Q& bad) {
        assert(!drawWild(bad,f.data(),budget,kCols,kRows));
    };
    assert(!drawWild<Q>(q,nullptr,budget,kCols,kRows));
    assert(!draw<Q>(nullptr,budget,kCols,kRows,q.x0,q.y0,kTile,2,1,53,false,glow));
    assert(!draw(f.data(),budget,kCols,kRows,q.x0,q.y0,kTile,2,1,240,false,glow));
    for(int stage=-1;stage<=3;++stage)for(int side=-2;side<=2;++side) {
        if(stage>=0 && stage<=2 && std::abs(side)==1)continue;
        const auto bad=command(stage,side,0,false,glow);
        reject(bad);
        assert(!draw(f.data(),budget,kCols,kRows,bad.x0,bad.y0,kTile,stage,side,0,false,glow));
    }
    for(auto field:{&Q::u0,&Q::v0,&Q::tr,&Q::y1}) {
        auto bad=q;
        bad.*field+=.5f;
        reject(bad);
    }
    for(float v:{std::numeric_limits<float>::infinity(),std::numeric_limits<float>::quiet_NaN(),
                 -65537.f,65537.f}) {
        for(auto field:{&Q::x0,&Q::y0,&Q::x1,&Q::y1,&Q::u0,&Q::v0,&Q::tr}) {
            auto bad=q;
            bad.*field=v;
            reject(bad);
        }
        assert(!drawWild(q,f.data(),budget,v,kRows) && !drawWild(q,f.data(),budget,kCols,v));
    }
    assert(!drawWild(q,f.data(),budget,0,kRows) && !drawWild(q,f.data(),budget,kCols,0));
    auto bad=q;
    bad.tr=2;reject(bad);
    bad=q;bad.y1=-1;reject(bad);
    bad.y1=240;reject(bad);
    bad=q;bad.x1=.99f;reject(bad);
    bad.x1=2049;reject(bad);
    for(int stage=0;stage<3;++stage)for(int side:{-1,1}) {
        const auto site=command(stage,side,0,true,glow);
        for(unsigned room=0;room<budget;++room) {
            assert(!drawWild(site,f.data(),room,kCols,kRows));
            assert(!draw(f.data(),room,kCols,kRows,site.x0,site.y0,kTile,stage,side,0,true,glow));
        }
    }
    for(float u:{1.f,23.75f,2048.f}) {
        auto edge=q;
        edge.x1=u;
        edge.x0=-7*u;reject(edge);
        edge.x0=kCols+7*u;reject(edge);
        edge.x0=q.x0;edge.y0=0;reject(edge);
        edge.y0=kRows+10*u;reject(edge);
    }
    assert(!std::memcmp(f.data(),empty.data(),sizeof(f)));
    for(float u:{1.f,23.75f,2048.f}) {
        auto edge=q;
        edge.x1=u;
        for(float x:{1-7*u,kCols+7*u-1}) {
            edge.x0=x;
            assert(drawWild(edge,f.data(),budget,kCols,kRows)>0);
        }
        edge.x0=q.x0;
        for(float y:{1.f,kRows+10*u-1}) {
            edge.y0=y;
            assert(drawWild(edge,f.data(),budget,kCols,kRows)>0);
        }
    }
}

// Look through the submitted quads in reverse. An obscured cue must fail
// even if its original command was present. Samples rise from the skull floor.
void guidance(const Frame& f,unsigned n,const Q& q) {
    const auto pixel=[&](int rise) {
        const float x=q.x0+.5f,y=kFloor-rise-.5f;
        for(unsigned i=n;i>0;--i) {
            const auto& a=f[i];
            if(x<a.x0 || x>=a.x1 || y<a.y0 || y>=a.y1)continue;
            if(a.ta!=1 || a.tr!=a.br || a.tg!=a.bg || a.tb!=a.bb)return 0u;
            const auto byte=[](float c){return unsigned(c*255+.5f);};
            return byte(a.tr)<<16|byte(a.tg)<<8|byte(a.tb);
        }
        return 0u;
    };
    const bool glow=q.ba==13;
    if(glow && q.u0==0)return;
    constexpr unsigned pearl=0xebffea;
    assert(pixel(54)==(q.u0==0?0x96b2c3u:pearl));
    if(!glow)return;
    const int t=q.tr==0?60:int(q.y1);
    // The bottom pixel can meet the rising gold shaft when the tear lands.
    // Its upper pixel must remain visible throughout that contact.
    assert(pixel(47-(t%60)*33/60)==pearl);
    assert((pixel(3)==pearl)==(q.u0==2));
}

// Compare the dispatcher to the direct renderer, with nonzero guards on both
// sides. The low-graphics budget must contain either a whole layer or none.
unsigned render(Frame& frame,const Q& q) {
    const bool glow=q.ba==13;
    const unsigned budget=glow?kGlow:kBudget;
    Frame guard{};
    std::memset(guard.data(),0x5a,sizeof(guard));
    frame=guard;
    const unsigned n=drawWild(q,frame.data()+1,budget,kCols,kRows);
    assert(n<=budget && n==(glow?(q.u0==0?0u:q.u0==1?6u:14u):211u));
    assert(!std::memcmp(frame.data(),guard.data(),sizeof(Q)));
    assert(!std::memcmp(frame.data()+1+n,guard.data()+1+n,(frame.size()-1-n)*sizeof(Q)));
    Frame direct{};
    assert(draw(direct.data(),budget,kCols,kRows,q.x0,q.y0,q.x1,int(q.u0),int(q.v0),
                unsigned(q.y1),q.tr==0,glow)==n);
    assert(!std::memcmp(frame.data()+1,direct.data(),n*sizeof(Q)));
    assert(!drawWild(q,guard.data()+1,budget-1,kCols,kRows));
    Frame untouched{};
    std::memset(untouched.data(),0x5a,sizeof(untouched));
    assert(!std::memcmp(guard.data(),untouched.data(),sizeof(guard)));
    for(unsigned i=1;i<=n;++i) {
        const auto& a=frame[i];
        assert(!a.flags && !a.u0 && !a.v0 && !a.u1 && !a.v1);
        assert(a.x0>=6 && a.x1<=kCols-6 && a.x0<a.x1);
        assert(a.y0>=kFloor-10*kTile && a.y1<=kFloor && a.y0<a.y1);
        if(glow)assert(a.x0>=q.x0-5 && a.x1<=q.x0+5 && a.y0>=kFloor-59);
        assert(a.ta>0 && a.ta<=1 && a.ba==a.ta);
        for(float c:{a.tr,a.tg,a.tb,a.br,a.bg,a.bb})assert(c>=0 && c<=1);
    }
    guidance(frame,n,q);
    return n;
}

void sweep() {
    unsigned peaks[3]{},glints[3]{},frames=0;
    for(int stage=0;stage<3;++stage)for(bool reduced:{false,true})for(bool glow:{false,true}) {
        Frame first{},right{},left{};
        bool moved=false;
        for(unsigned tick=0;tick<240;++tick) {
            const auto n=render(right,command(stage,1,tick,reduced,glow));
            assert(render(left,command(stage,-1,tick,reduced,glow))==n);
            for(unsigned i=1;i<=n;++i) {
                auto reflection=right[i];
                reflection.x0=kCols-right[i].x1;
                reflection.x1=kCols-right[i].x0;
                assert(!std::memcmp(&reflection,&left[i],sizeof(Q)));
            }
            if(!tick)first=right;
            else if(std::memcmp(first.data(),right.data(),sizeof(first)))moved=true;
            auto& peak=glow?glints[stage]:peaks[stage];
            peak=std::max(peak,n);
            frames+=4;
        }
        assert(moved==(!reduced && (!glow || stage>0)));
    }
    assert(frames==11520 && glints[0]==0);
    std::printf("WHALEFALL_PASS %u draws, backgrounds %u/%u/%u of %u, glints %u/%u/%u of %u\n",
                frames,peaks[0],peaks[1],peaks[2],kBudget,glints[0],glints[1],glints[2],kGlow);
}

// A host-only rock shelf. Both art layers below are the native draw commands.
unsigned backdrop(int x,int y) {
    const int edge=std::min({x,y,kCols-1-x,kRows-1-y});
    if(edge<2)return 0x090915;
    if(edge==2)return 0x423858;
    const int seam=x%kTile;
    if(y>=kFloor) {
        const int row=y-kFloor;
        if(!row)return seam?0x54516d:0x322d4c;
        if(!seam || (row==4 && seam<=3))return 0x151429;
        const int chip=(x*47+y*23+x*y*37)%41;
        if(row==1)return 0x393252;
        if(chip<3)return 0x302a47;
        return row>6?0x19162e:0x231e3b;
    }
    const int dx=std::abs(x-kCols/2),dy=std::abs(y-76);
    const int d=std::max(dx,dy)+std::min(dx,dy)/2;
    const int halo=std::max(0,24-d/4);
    const int arch=(x/7*11)%13+std::max(0,dx-41);
    if(y<arch)return 0x101024;
    if(y<arch+5)return 0x16152d;
    return 0x0c0c20+((halo/3)<<16)+((halo*3/4)<<8)+halo;
}

void raster(Image& image,int stage,int side,unsigned tick) {
    for(int y=0;y<kRows;++y)for(int x=0;x<kCols;++x)image[y*kCols+x]=backdrop(x,y);
    for(bool glow:{false,true}) {
        Frame frame{};
        const unsigned n=render(frame,command(stage,side,tick,false,glow));
        for(unsigned i=1;i<=n;++i) {
            const auto& a=frame[i];
            for(int y=int(a.y0);y<int(a.y1);++y) {
                const float t=(y+.5f-a.y0)/(a.y1-a.y0);
                for(int x=int(a.x0);x<int(a.x1);++x) {
                    auto& dst=image[y*kCols+x];
                    auto channel=[&](int shift,float top,float bottom) {
                        const float src=(top+(bottom-top)*t)*255.f;
                        return unsigned(src*a.ta+(dst>>shift&255)*(1-a.ta)+.5f)<<shift;
                    };
                    dst=channel(16,a.tr,a.br)|channel(8,a.tg,a.bg)|channel(0,a.tb,a.bb);
                }
            }
        }
    }
}

void sheet(const char* path) {
    constexpr int scale=4;
    std::array<Image,3> panels{};
    raster(panels[0],0,1,42);
    raster(panels[1],1,1,160);
    raster(panels[2],2,-1,46);
    assert(panels[0]!=panels[1] && panels[1]!=panels[2] && panels[0]!=panels[2]);
    std::ofstream out(path,std::ios::binary);
    out<<"P6\n"<<kCols*3*scale<<' '<<kRows*scale<<"\n255\n";
    for(int y=0;y<kRows;++y)for(int dy=0;dy<scale;++dy)for(const auto& image:panels)
        for(int x=0;x<kCols;++x)for(int dx=0;dx<scale;++dx)for(int shift:{16,8,0})
            out.put(char((image[y*kCols+x]>>shift)&255));
    out.close();
    assert(out.good());
}
} // namespace

int main(int argc,char** argv) {
    admission(false);
    admission(true);
    sweep();
    if(argc>=2)sheet(argv[1]);
}
