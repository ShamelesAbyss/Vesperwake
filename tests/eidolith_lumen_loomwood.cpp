// SPDX-License-Identifier: Apache-2.0
// C++17, app/src/main/cpp on the include path. No window or GPU required.
#include "eidolith_vitrial.hpp"
#include <array>
#include <cassert>
#include <chrono>
#include <cstdio>
#include <cstring>

using namespace eidolith::lumen;
namespace {
struct Q {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
static_assert(sizeof(Q)==68);
using Sky=vitrial::Sky<Q>;
using Frame=std::array<Q,kVistaMaximum+1>;
Frame picture{},tail{},prior{};

// Losing even the last stitch cancels the entire wing case, without
// touching the earlier sky, asking for a fresh buffer or moving the HUD.
void atomic() {
    for(unsigned id:{9u,10u})for(unsigned quality=1;quality<=4;++quality) {
        auto draw=[&](unsigned limit) {
            Sky s{picture.data(),410,440,0,400,15,0,.83f,142,0,false};
            s.region=id;
            s.quality=quality;
            s.limit=limit;
            s.bar(0,0,8,8,0xff112233u);
            const auto a=id==9?loomwood::amber:loomwood::orchid;
            s.group([&]{loomwood::spindle(s,a,131,212,202,4);});
            return s;
        };
        const auto full=draw(120);
        assert(full.count>72 && full.count<=110 && !full.deferred && !full.dropped);
        const auto old=picture[0];
        picture[full.count-1].flags=73;
        const auto held=draw(full.count-1);
        assert(held.count==1 && held.deferred==full.count-1 && !held.dropped);
        assert(!std::memcmp(&old,&picture[0],sizeof(Q)) && picture[full.count-1].flags==73);
    }
}

// The near anchor drifts .023 columns per tile. With a 250-pixel pitch,
// a four-tile pan across x=0 moves all five pinned threads exactly 23px.
// Use the colored heart of each cocoon, not the moving moths, as the pin.
void pan() {
    for(unsigned id:{9u,10u}) {
        auto pins=[&](float eye,int delta) {
            Sky s{picture.data(),250.f/.323f,626,eye,622,20,0,.83f,142,0,false};
            s.region=id;
            s.quality=2;
            loomwood::draw(s,20,0);
            std::array<int,8> points{};
            unsigned n=0;
            const auto mark=(id==9?loomwood::amber:loomwood::orchid).heart;
            for(unsigned j=0;j<s.count;++j) {
                const auto& q=picture[j];
                if(q.ta!=237.f/255 || q.tr!=vitrial::channel(mark,16) ||
                   q.tg!=vitrial::channel(mark,8) || q.tb!=vitrial::channel(mark,0) ||
                   (q.y1-q.y0)<12 || (q.y1-q.y0)>19)continue;
                if(q.x0+delta<32 || q.x0+delta>735)continue;
                assert(n<points.size());
                points[n++]=int(q.x0)+delta;
            }
            assert(n>=2 && !s.dropped && !s.deferred);
            return points;
        };
        const auto from=pins(-2,0);
        assert(from==pins(2,23));
    }
}

void sweep(unsigned cap,unsigned quality) {
    constexpr unsigned samples=640;
    std::array<float,samples> times{};
    unsigned peak=0,cost=0,added=0;
    double area=0;
    for(unsigned i=0;i<samples;++i) {
        const unsigned id=9+i%2,j=i/2;
        const float w=j%4==0?541:j%4==1?1482:j%4==2?2304:916;
        const float h=j%4==0?1199:j%4==1?1340:j%4==2?890:412;
        const float u=std::max(w/74,h/58)+float(j%35)*.72f;
        const Q command{float(int(j)-160)*279.5f,h,u,float(j%2?j*31%1440:0),.7f,0,
            float(id),float(j*13157%65536),float(j%71),.28f,.18f,.4f,.23f,0,1,1,kVistaCommand};
        VistaStats stats{};
        picture[cap].flags=285;
        const unsigned n=drawVitrial(command,picture.data(),cap,w,h,{},&stats);
        assert(n && stats.emitted==n && n<=cap && picture[cap].flags==285);
        assert(!stats.dropped && !stats.deferred && stats.attempted==n+stats.culled);
        peak=std::max(peak,n);

        const float d=std::min({u,w*.047f,h*.038f});
        const float dy=d*std::sin(command.tr*.09817477f);
        Sky s{tail.data(),w,h,command.x0,h*.91f,d,command.y1*.00436332313f,.7f,
              unsigned(command.v1),.23f,false};
        s.region=id;
        s.quality=quality;
        s.limit=cap;
        const auto begin=std::chrono::steady_clock::now();
        loomwood::draw(s,d,dy);
        times[i]=std::chrono::duration<float,std::micro>(std::chrono::steady_clock::now()-begin).count();
        assert(s.count<n && !s.deferred && !s.dropped);
        if(quality)assert(s.count>=100);
        else assert(!s.count);
        // The original command precedes the complete native addition.
        assert(!std::memcmp(picture.data()+n-s.count,tail.data(),s.count*sizeof(Q)));
        cost=std::max(cost,s.count);
        added+=s.count;
        for(unsigned k=0;k<s.count;++k) {
            const auto& q=tail[k];
            assert(!q.flags && q.x0<q.x1 && q.y0<q.y1 && q.x0<w && q.y0<h && q.x1>0 && q.y1>0);
            area+=(std::min(w,q.x1)-std::max(0.f,q.x0))*(std::min(h,q.y1)-std::max(0.f,q.y0))/(w*h);
        }
        auto test=s;
        test.dst=prior.data();
        test.count=0;
        test.t+=1.74f;
        loomwood::draw(test,d,dy);
        if(quality)assert(test.count!=s.count || std::memcmp(prior.data(),tail.data(),s.count*sizeof(Q)));
        test.count=0;
        test.t=s.t;
        loomwood::draw(test,d,dy);
        assert(test.count==s.count && !std::memcmp(prior.data(),tail.data(),s.count*sizeof(Q)));
        // Both sky slots in a biome transition inherit inverse opacity.
        auto faded=command;
        faded.bg=.5f;
        assert(drawVitrial(faded,prior.data(),cap,w,h)==n);
        for(unsigned k=0;k<n;++k) {
            auto q=picture[k];
            q.ta*=.5f;q.ba*=.5f;
            assert(!std::memcmp(&q,&prior[k],sizeof(Q)));
        }
    }
    std::sort(times.begin(),times.end());
    std::printf("LOOMWOOD_PASS cap=%u frames=%u totalPeak=%u addedPeak=%u addedMean=%.1f "
                "addedFill=%.3f hostP50=%.2fus hostP95=%.2fus\n",cap,samples,peak,cost,
                double(added)/samples,area/samples,times[samples/2],times[samples*95/100]);
}
}
int main() {
    for(unsigned id=0;id<=23;++id)if(id!=9 && id!=10) {
        Sky s{picture.data(),916,412,19,366,15,0,.81f,142,0,false};
        s.region=id;
        s.quality=4;
        loomwood::draw(s,15,0);
        assert(!s.count && !s.culled && !s.dropped && !s.deferred);
    }
    atomic();
    pan();
    unsigned quality=0;
    for(unsigned cap:{800u,1600u,2048u,4096u,8192u})sweep(cap,quality++);
}
