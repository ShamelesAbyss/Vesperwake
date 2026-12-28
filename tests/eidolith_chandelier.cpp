// SPDX-License-Identifier: Apache-2.0
// Build as C++17 with -Iapp/src/main/cpp. Optional PPM outputs: mushroom, reef.
#include "eidolith_wild.hpp"
#include <array>
#include <cassert>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <limits>

namespace {
using namespace eidolith::lumen::chandelier;
using eidolith::lumen::drawWild;
struct Q {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
static_assert(sizeof(Q)==68 && kBudget<=eidolith::lumen::kReedBudget);
constexpr int kCols=72,kRows=72,kCenter=kCols/2,kTop=7,kTile=20;
using Frame=std::array<Q,kBudget+1>;
using Image=std::array<unsigned,kCols*kRows>;
struct Target { int stage,mineral,dx,dy; };
constexpr Target samples[]={
    {0,0,0,0},{1,0,0,0},{2,1,-4,2},{2,2,0,6},{2,3,4,1},
    {2,2,0,-1},{2,3,1,2},{2,1,-2,1},{2,3,-4,1},{2,1,0,3}
};
Q command(Target p,int variant,unsigned t,bool still) {
    return {kCenter,kTop,kTile,float(t),float(p.stage),float(variant),float(p.mineral),0,
            float(!still),float(p.dx),float(p.dy),0,0,0,0,9,8};
}
unsigned render(Frame& f,Target p,int variant,unsigned t,bool still) {
    f.back().flags=0xabcde;
    const auto q=command(p,variant,t,still);
    const unsigned n=drawWild(q,f.data(),kBudget,kCols,kRows);
    assert(n>0 && n<kBudget && f.back().flags==0xabcde);
    Frame wrapped{};
    assert(draw(wrapped.data(),kBudget,kCols,kRows,kCenter,kTop,kTile,p.stage,variant,p.mineral,
                p.dx,p.dy,t+240,still)==n);
    assert(!std::memcmp(f.data(),wrapped.data(),n*sizeof(Q)));
    return n;
}

unsigned rgb(const Q&);
void chord() {
    Frame a{},b{},f{};
    unsigned peak=0,count=0;
    for(int side:{-1,1})for(int d:{2,3,4})for(int cap:{0,1,2})for(int t=0;t<240;++t) {
        Q q=command({2,3,side*d,1},cap,t,false);
        q.x0=200; q.v1=float(-8*side);
        const auto wave=[&](Q m,Frame& dst) {
            dst.back().flags=0xface;
            const unsigned n=drawWild(m,dst.data(),kBudget,400,80);
            assert(n && n<kBudget && dst.back().flags==0xface);
            return n;
        };
        const auto n=wave(q,a);
        peak=std::max(n,peak);++count;
        assert(rgb(a[n-3])==0xfffcd6);
        // The moving sparks and all three lips mirror around the ceiling.
        Q other=q;
        other.v1*=-1;other.tg*=-1;
        assert(wave(other,b)==n);
        unsigned lips=0,brackets=0;
        for(unsigned i=0;i<n;++i) {
            if(rgb(a[i])==0xffce76) {
                const int cx=200+20*side*(d-8-(lips==2));
                assert(a[i].x0==cx-6 && a[i].x1==cx+6 && a[i].y0==kTop+(lips?48:28));
                ++lips;
            } else if(rgb(a[i])==0xffad69) {
                assert(a[i].x0==200+20*side*d-7);
                ++brackets;
            } else continue;
            assert(a[i].x0+b[i].x1==400 && a[i].y0==b[i].y0);
        }
        assert(lips==3 && brackets==1);
        q.tr=0;
        const auto held=wave(q,a);
        q.y1=0;
        assert(wave(q,b)==held && !std::memcmp(a.data(),b.data(),held*sizeof(Q)));
    }
    for(int i=0;i<=6;++i) {
        Q q=command({2,3,3,1},1,6,false);
        q.v1=-8;
        if(i==0)q.tg=-3;
        if(i==1)q.tb=2;
        if(i==2)q.u1=2;
        if(i==3)q.v0=3;
        if(i==4)q.v1=-7;
        if(i==5)q.v1=-8.5f;
        if(i==6)q.u0=1;
        assert(!drawWild(q,f.data(),kBudget,400,80));
    }
    std::printf("OVERTONES_PASS %u poses, 3 sockets, both walls, reduced motion, peak %u/%u\n",count,peak,kBudget);
}

void admission() {
    Frame f{},empty{};
    const auto q=command(samples[2],1,6,false);
    auto rejects=[&](Q bad){assert(!drawWild(bad,f.data(),kBudget,kCols,kRows));};
    assert(!drawWild<Q>(q,nullptr,kBudget,kCols,kRows));
    assert(!drawWild(q,f.data(),kBudget-1,kCols,kRows));
    for(auto field:{&Q::u0,&Q::v0,&Q::u1,&Q::tr,&Q::y1,&Q::tg,&Q::tb}) {
        auto bad=q;
        bad.*field+=.5f;
        rejects(bad);
    }
    for(const auto& v:{-256.f,65537.f,std::numeric_limits<float>::quiet_NaN(),
                       std::numeric_limits<float>::infinity()}) {
        for(auto field:{&Q::x0,&Q::y0,&Q::x1,&Q::y1,&Q::u0,&Q::v0,&Q::u1,&Q::tr,&Q::tg,&Q::tb}) {
            auto bad=q;
            bad.*field=v;
            rejects(bad);
        }
        assert(!drawWild(q,f.data(),kBudget,v,kRows) && !drawWild(q,f.data(),kBudget,kCols,v));
    }
    for(Target bad: {Target{0,1,0,0},{1,0,-1,0},{1,2,0,3},{2,0,0,5},{2,4,0,4},{3,2,3,4}})
        rejects(command(bad,1,0,false));
    rejects(command(samples[1],4,0,false));
    rejects(command(samples[1],-1,0,false));
    assert(!drawWild(command(samples[1],3,0,false),f.data(),kBudget-1,kCols,kRows));
    rejects(command(samples[2],0,240,false));
    auto bad=q;
    bad.tr=2;
    rejects(bad);
    bad=q;bad.x0=-30;rejects(bad);
    bad.x0=kCols+30;rejects(bad);
    bad=q;bad.y0=-60;rejects(bad);
    bad.y0=kRows;rejects(bad);
    assert(!std::memcmp(f.data(),empty.data(),sizeof(f)));
    for(int dx=-5;dx<=5;++dx)for(int dy=-2;dy<=7;++dy) {
        const int d=std::abs(dx);
        const bool valid=(d==0 && (dy==-1 || (dy>=3 && dy<=6))) ||
                         (dy==1 && d>=2 && d<=4) || (dy==2 && d>=1 && d<=4);
        for(int variant=0;variant<4;++variant) {
            const auto target=command({2,3,dx,dy},variant,200,false);
            assert((drawWild(target,f.data(),kBudget,kCols,kRows)>0)==valid);
        }
    }
    for(float tile:{1.f,23.75f,2048.f}) {
        auto clipped=q;
        clipped.x0=-.5f*tile;
        clipped.y0=-.5f*tile;
        clipped.x1=tile;
        assert(drawWild(clipped,f.data(),kBudget,kCols,kRows));
    }
}

unsigned channel(float v) {
    assert(v>=0 && v<=1);
    return unsigned(v*255+.5f);
}
unsigned rgb(const Q& a) {
    return channel(a.tr)<<16|channel(a.tg)<<8|channel(a.tb);
}
void sweep(bool reef) {
    unsigned peak[3]{},frames=0;
    auto check=[&](Target p,int variant,bool still) {
        Frame first{};
        unsigned start=0;
        bool moved=false,open=false,closed=false;
        for(unsigned t=0;t<240;++t) {
            Frame f{};
            const auto n=render(f,p,variant,t,still);
            frames+=2;
            peak[p.stage]=std::max(peak[p.stage],n);
            if(!t) { first=f;start=n; }
            moved|=start!=n || std::memcmp(first.data(),f.data(),n*sizeof(Q))!=0;
            for(unsigned i=0;i<n;++i) {
                const auto& a=f[i];
                assert(!a.flags && !a.u0 && !a.v0 && !a.u1 && !a.v1);
                assert(a.x0>=kCenter-30 && a.x1<=kCenter+30 && a.x0<a.x1);
                assert(a.y0>=kTop && a.y1<=kTop+60 && a.y0<a.y1);
                if(a.y1>kTop+40)assert(a.x0>=kCenter-10 && a.x1<=kCenter+10);
                assert(a.ta==a.ba && a.ta>0 && a.ta<=1);
                for(float c:{a.tr,a.tg,a.tb,a.br,a.bg,a.bb})assert(c>=0 && c<=1);
            }
            // The pearly head turns toward the target, followed by three
            // sparks on the mineral bearing even when the wings close.
            assert(n>=(reef?45u:31u)+3u);
            const auto& body=f[n-4];
            const auto& head=f[n-3];
            assert(rgb(head)==0xfffcd6 && rgb(body)==0x15132f);
            const bool folded=f[n-(reef?29:17)].ta<1;
            const unsigned wings=reef?(folded?29:45):(folded?17:31);
            const auto& halo=f[n-wings];
            assert(halo.x1-halo.x0+halo.y1-halo.y0==(reef?21:19));
            open|=!folded;
            closed|=folded;
            if(p.stage==2) {
                constexpr unsigned color[]={0,0xc8cfff,0xff9554,0x90faff};
                const int mx=kCenter+(p.dx>0)-(p.dx<0);
                const int my=kTop+50+std::abs(int(still?0:t%80)-40)/14-1;
                const int vx=kCenter+20*p.dx-mx,vy=kTop+20*p.dy+10-my;
                const int scale=std::max(std::abs(vx),std::abs(vy));
                assert((head.x0+head.x1-2*mx)*vx+(head.y0+head.y1-2*my)*vy>0);
                for(int j=0;j<3;++j) {
                    const auto& spark=f[n-wings-3+j];
                    assert(spark.x0==mx+vx*(6+j)/scale && spark.y0==my+vy*(6+j)/scale);
                    assert(rgb(spark)==color[p.mineral]);
                }
            }
        }
        assert(moved!=still && open==(p.stage!=0) && closed==(!p.stage || !still));
    };
    if(reef) {
        for(bool still:{false,true}) {
            check(samples[0],3,still);
            check(samples[1],3,still);
            for(int dx=-4;dx<=4;++dx)for(int dy=-1;dy<=6;++dy)
                for(int mineral=1;mineral<=3;++mineral)
                    if(accepts(2,3,mineral,dx,dy))check({2,mineral,dx,dy},3,still);
        }
        // Two resting stages plus three minerals on each of 19 legal rays.
        assert(frames==(2+3*19)*2*240*2);
    } else {
        for(auto p:samples)for(int variant=0;variant<3;++variant)for(bool still:{false,true})
            check(p,variant,still);
    }
    assert(peak[0]<peak[1] && peak[1]+3==peak[2] && peak[2]<kBudget);
    std::printf("%s_PASS %u draws, peak %u asleep / %u lit / %u guiding, budget %u\n",
                reef?"GLASSREEF":"CHANDELIER",frames,peak[0],peak[1],peak[2],kBudget);
}

Image raster(const Frame& f,unsigned n) {
    // Test backdrop only. The WLD1 visitor runs behind actual cave tiles.
    Image image{};
    for(int j=0;j<kRows;++j)for(int i=0;i<kCols;++i) {
        const int d=std::abs(i-kCenter)+std::abs(j-26);
        const int value=std::max(0,46-d);
        unsigned color=0x0e0d26+((value/4)<<16)+((value/3)<<8)+value;
        if(j<kTop)color=(j>3?0x332c51:0x25203e);
        if(j==kTop-1)color=0x595177;
        if(j>=kRows-2 || i==0 || i==kCols-1)color=0x0b0a1d;
        image[j*kCols+i]=color;
    }
    for(unsigned i=0;i<n;++i) {
        const auto& a=f[i];
        for(int j=int(a.y0);j<a.y1;++j) {
            const float t=(j+.5f-a.y0)/(a.y1-a.y0);
            const auto src=channel(a.tr+(a.br-a.tr)*t)<<16|
                           channel(a.tg+(a.bg-a.tg)*t)<<8|channel(a.tb+(a.bb-a.tb)*t);
            const auto alpha=channel(a.ta);
            for(int k=int(a.x0);k<a.x1;++k) {
                auto& dst=image[j*kCols+k];
                unsigned mixed=0;
                for(int shift:{16,8,0})
                    mixed|=(((src>>shift&255)*alpha+(dst>>shift&255)*(255-alpha)+127)/255)<<shift;
                dst=mixed;
            }
        }
    }
    return image;
}

void sheet(const char* path,bool reef) {
    // Columns show mushroom sites or reef poses. Rows are the three Rust stages. The upper
    // left and lower right panels show reduced motion.
    constexpr int scale=5;
    constexpr unsigned ticks[]={0,38,66,12,0,32,24,44,0};
    constexpr unsigned reefTicks[]={0,19,57,6,12,15,6,30,0};
    std::ofstream out(path,std::ios::binary);
    out<<"P6\n"<<kCols*3*scale<<' '<<kRows*3*scale<<"\n255\n";
    for(int stage=0;stage<3;++stage) {
        std::array<Image,3> row{};
        for(int variant=0;variant<3;++variant) {
            Frame f{};
            const int i=stage*3+variant;
            const auto n=render(f,samples[stage==2?2+variant:stage],reef?3:variant,
                                reef?reefTicks[i]:ticks[i],i==0 || i==8);
            row[variant]=raster(f,n);
        }
        assert(row[0]!=row[1] && row[1]!=row[2] && row[0]!=row[2]);
        for(int j=0;j<kRows;++j)for(int i=0;i<scale;++i)for(const auto& panel:row)
            for(int k=0;k<kCols;++k)for(int m=0;m<scale;++m)for(int shift:{16,8,0})
                out.put(char((panel[j*kCols+k]>>shift)&255));
    }
    assert(out.good());
}
} // namespace

int main(int argc,char** argv) {
    admission();
    chord();
    sweep(false);
    sweep(true);
    if(argc>=2)sheet(argv[1],false);
    if(argc>=3)sheet(argv[2],true);
}
