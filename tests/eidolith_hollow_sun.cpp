// SPDX-License-Identifier: Apache-2.0
// Build as C++17 with -Iapp/src/main/cpp. Optional argument: native art plate (PPM).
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
using eidolith::lumen::hollow_sun::draw;
using eidolith::lumen::hollow_sun::kBudget;
struct Q {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
static_assert(sizeof(Q)==68 && kBudget==224 && kBudget<=eidolith::lumen::kReedBudget);
constexpr int kTile=12,kCols=11*kTile,kRows=11*kTile,kX=kCols/2,kY=kRows-kTile/2;
using Frame=std::array<Q,kBudget+2>;
using Image=std::array<unsigned,kCols*kRows>;
struct Site { int stage,side; };
constexpr Site sites[]={{0,0},{1,-1},{1,1},{2,-1},{2,1}};

Q command(Site site,unsigned tick,bool reduced) {
    return {kX,kY,kTile,float(tick),float(site.stage),float(site.side),0,0,
            float(!reduced),0,0,0,0,0,0,10,8};
}

void admission() {
    const auto q=command({2,-1},53,false);
    Frame f{},empty{};
    auto reject=[&](Q bad){assert(!drawWild(bad,f.data(),kBudget,kCols,kRows));};
    assert(!drawWild<Q>(q,nullptr,kBudget,kCols,kRows));
    assert(!draw<Q>(nullptr,kBudget,kCols,kRows,kX,kY,kTile,2,-1,53,false));
    assert(!draw(f.data(),kBudget,kCols,kRows,kX,kY,kTile,2,-1,240,false));
    for(auto site:sites)for(unsigned room:{0u,1u,kBudget-1}) {
        assert(!drawWild(command(site,0,true),f.data(),room,kCols,kRows));
        assert(!draw(f.data(),room,kCols,kRows,kX,kY,kTile,site.stage,site.side,53,false));
    }
    for(int stage=-1;stage<=3;++stage)for(int side=-2;side<=2;++side) {
        if(stage==0 ? side==0 : (stage==1 || stage==2) && std::abs(side)==1)continue;
        reject(command({stage,side},0,false));
        assert(!draw(f.data(),kBudget,kCols,kRows,kX,kY,kTile,stage,side,53,false));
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
        assert(!drawWild(q,f.data(),kBudget,v,kRows) && !drawWild(q,f.data(),kBudget,kCols,v));
    }
    auto bad=q;
    bad.tr=2;reject(bad);
    bad=q;bad.y1=-1;reject(bad);
    bad.y1=240;reject(bad);
    bad=q;bad.x1=.99f;reject(bad);
    bad.x1=2049;reject(bad);
    bad=q;bad.x0=-5*kTile;reject(bad);
    bad.x0=kCols+5*kTile;reject(bad);
    bad=q;bad.y0=0;reject(bad);
    bad.y0=kRows+10*kTile;reject(bad);
    assert(!std::memcmp(f.data(),empty.data(),sizeof(f)));
    for(auto site:sites)for(unsigned tick=0;tick<240;++tick) {
        auto light=command(site,tick,false);
        light.ba=11;
        constexpr unsigned cap=eidolith::lumen::hollow_sun::kGlow;
        Frame out{};
        assert(!drawWild(light,out.data(),cap-1,kCols,kRows));
        assert(!std::memcmp(out.data(),empty.data(),sizeof(out)));
        out[cap].flags=0x1234;
        const auto n=drawWild(light,out.data(),cap,kCols,kRows);
        assert(n==(site.stage==0 ? 0u : site.stage==1 ? 6u : 16u));
        assert(out[cap].flags==0x1234);
        for(unsigned j=0;j<n;++j) {
            const int center=kX+(j<6?0:site.side*kTile);
            assert(out[j].x0>=center-6 && out[j].x1<=center+6);
            assert(out[j].y1<=kY && out[j].y0>=kY-(j<6 ? 120 : 12));
        }
    }
    // One pixel of overlap on any edge must still admit the whole batch.
    for(float u:{1.f,23.75f,2048.f}) {
        auto edge=q;
        edge.x1=u;
        for(float x:{1-5*u,kCols+5*u-1}) {
            edge.x0=x;
            assert(drawWild(edge,f.data(),kBudget,kCols,kRows));
        }
        edge.x0=kX;
        for(float y:{1.f,kRows+10*u-1}) {
            edge.y0=y;
            assert(drawWild(edge,f.data(),kBudget,kCols,kRows));
        }
    }
}

unsigned render(Frame& f,Site site,unsigned tick,bool reduced) {
    const auto q=command(site,tick,reduced);
    constexpr unsigned guard=0x5eed;
    for(auto& a:f)a.flags=guard;
    const unsigned n=drawWild(q,f.data()+1,kBudget,kCols,kRows);
    assert(n>0 && n<=kBudget && f[0].flags==guard);
    for(unsigned i=n+1;i<f.size();++i)assert(f[i].flags==guard);
    Frame direct{};
    assert(draw(direct.data(),kBudget,kCols,kRows,kX,kY,kTile,site.stage,site.side,
                tick,reduced)==n);
    assert(!std::memcmp(f.data()+1,direct.data(),n*sizeof(Q)));
    for(unsigned i=1;i<=n;++i) {
        const auto& a=f[i];
        assert(!a.flags && !a.u0 && !a.v0 && !a.u1 && !a.v1);
        assert(a.x0>=kX-5*kTile && a.x1<=kX+5*kTile && a.x0<a.x1);
        assert(a.y0>=kY-10*kTile && a.y1<=kY && a.y0<a.y1);
        assert(a.ta>0 && a.ta<=1 && a.ba==a.ta);
        for(float c:{a.tr,a.tg,a.tb,a.br,a.bg,a.bb})assert(c>=0 && c<=1);
    }
    return n;
}

// Read the last covering quad so an obscured or truncated guide fails too.
// The SUN1 floor lens is x=0, the paid lamp at -2*side, and the actual
// stone the player needs to cut at +side. Coordinates rise from the floor.
void guidance(const Frame& f,unsigned n,Site site) {
    auto solid=[&](int x,int rise) {
        const float px=kX+x+.5f,py=kY-rise-.5f;
        for(unsigned i=n;i>0;--i) {
            const auto& a=f[i];
            if(px<a.x0 || py<a.y0 || px>=a.x1 || py>=a.y1)continue;
            if(a.ta!=1 || a.tr!=a.br || a.tg!=a.bg || a.tb!=a.bb)return 0u;
            auto byte=[](float c){return unsigned(c*255+.5f);};
            return byte(a.tr)<<16|byte(a.tg)<<8|byte(a.tb);
        }
        return 0u;
    };
    constexpr unsigned mint=0xc0fff0,gold=0xffb849,pearl=0xffffdf;
    assert((solid(0,0)==mint)==(site.stage!=0));
    for(int side:{-1,1}) {
        const int x=side*kTile;
        assert((solid(2*x,21)==mint)==(site.side==-side));
        const bool cut=site.stage==2 && site.side==side;
        assert((solid(x,0)==gold)==cut);
        if(!cut)continue;
        for(int i=-5;i<5;++i)assert(solid(x+i,0)==gold);
        assert(solid(x,10)==gold);
        bool arrow=false;
        for(int b=2;b<=4;++b)
            arrow|=solid(x,b)==pearl && solid(x-4,b+3)==pearl && solid(x+4,b+3)==pearl;
        assert(arrow);
    }
}

void sweep() {
    unsigned peak[3]{},frames=0;
    for(auto site:sites)for(bool reduced:{false,true}) {
        Frame first{};
        unsigned count=0;
        bool moved=false;
        for(unsigned tick=0;tick<240;++tick) {
            Frame f{};
            const auto n=render(f,site,tick,reduced);
            guidance(f,n,site);
            peak[site.stage]=std::max(peak[site.stage],n);
            if(!tick){first=f;count=n;}
            moved|=count!=n || std::memcmp(f.data()+1,first.data()+1,n*sizeof(Q))!=0;
            frames+=2;
        }
        assert(moved!=reduced);
    }
    assert(frames==4800 && peak[2]<kBudget);
    std::printf("HOLLOW_SUN_PASS %u draws, peak %u dormant / %u lit / %u primed, budget %u\n",
                frames,peak[0],peak[1],peak[2],kBudget);
}

// Host backdrop only. All light, projection and guidance come from WLD1.
unsigned backdrop(int x,int y) {
    if(x<2 || x>=kCols-2 || y<2 || y>=kRows-2)return 0x090817;
    if(y>=kY) {
        const int seam=(x+kTile/2)%kTile;
        if(y==kY)return seam?0x51496e:0x352e55;
        if(y==kY+1)return 0x322849;
        return seam==0?0x19162f:0x231e3a;
    }
    const int dx=std::abs(x-kX),dy=std::abs(y-(kY-6*kTile));
    const int d=std::max(dx,dy)+std::min(dx,dy)/2;
    const int v=std::max(0,25-d/5);
    return 0x0c0a20+((v/3)<<16)+((v/2)<<8)+v;
}

void raster(Image& image,Site site,unsigned tick,bool reduced) {
    Frame f{};
    const auto n=render(f,site,tick,reduced);
    for(int y=0;y<kRows;++y)for(int x=0;x<kCols;++x)image[y*kCols+x]=backdrop(x,y);
    // Pixel-centre coverage, vertical color ramp, straight alpha in draw order.
    const auto edge=[](float v){return int(std::ceil(v-.5f));};
    for(unsigned i=1;i<=n;++i) {
        const auto& a=f[i];
        for(int y=edge(a.y0);y<edge(a.y1);++y) {
            const float t=(y+.5f-a.y0)/(a.y1-a.y0);
            for(int x=edge(a.x0);x<edge(a.x1);++x) {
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

void sheet(const char* path) {
    // Columns follow the three SUN1 stages. Top row opens the left stone,
    // bottom row the right. The two opposite corners use reduced motion.
    constexpr int scale=4;
    constexpr unsigned ticks[]={0,43,90,63,127,0};
    std::ofstream out(path,std::ios::binary);
    out<<"P6\n"<<kCols*3*scale<<' '<<kRows*2*scale<<"\n255\n";
    for(int row=0;row<2;++row) {
        std::array<Image,3> panels{};
        for(int stage=0;stage<3;++stage) {
            const int i=3*row+stage;
            raster(panels[stage],{stage,stage?2*row-1:0},ticks[i],i==0 || i==5);
        }
        assert(panels[0]!=panels[1] && panels[1]!=panels[2] && panels[0]!=panels[2]);
        for(int y=0;y<kRows;++y)for(int dy=0;dy<scale;++dy)for(const auto& image:panels)
            for(int x=0;x<kCols;++x)for(int dx=0;dx<scale;++dx)for(int shift:{16,8,0})
                out.put(char((image[y*kCols+x]>>shift)&255));
    }
    out.close();
    assert(out.good());
}
} // namespace

int main(int argc,char** argv) {
    admission();
    sweep();
    if(argc>=2)sheet(argv[1]);
}
