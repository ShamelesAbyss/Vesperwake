// SPDX-License-Identifier: Apache-2.0
// Compile as C++17 with app/src/main/cpp on the include path.
#include "eidolith_vitrial.hpp"
#include <array>
#include <bitset>
#include <cassert>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>

using namespace eidolith::lumen;
namespace {
struct Q {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
static_assert(sizeof(Q)==68);
std::array<Q,kVistaMaximum+1> frame{},reverse{};
constexpr unsigned regions=7, frames=regions*160;

// Measure solid glyph outlines separately from pigment. A different tint,
// pulse, light gradient or instance order cannot count as a new ruin.
void silhouettes() {
    constexpr int width=208,height=280;
    using Form=std::bitset<width*height>;
    std::array<Form,regions*2> seen{};
    unsigned n=0,peak=0;
    for(unsigned style=9;style<=15;++style)for(bool ruin:{false,true}) {
        auto render=[&](unsigned limit,float time) {
            vitrial::Sky<Q> s{frame.data(),float(width),float(height),0,0,14,time,0,0,0,false};
            s.region=style;
            s.quality=4;
            s.limit=limit;
            s.group([&] {
                cellars::District<vitrial::Sky<Q>>{s,104,216,14,0x48956,ruin,
                    0xff320243u,0xff555367u,0xff670933u,0xff702435u}.draw();
            });
            return s;
        };
        const auto site=render(96,0);
        assert(site.count && !site.dropped && !site.deferred);
        peak=std::max(peak,site.count);
        auto& form=seen[n];
        for(unsigned j=0;j<site.count;++j) {
            const Q& q=frame[j];
            assert(q.x0>=0 && q.x1<=width && q.y0>=0 && q.y1<=height);
            for(int row=int(q.y0);row<int(q.y1);++row)
                for(int x=int(q.x0);x<int(q.x1);++x)form.set(row*width+x);
        }
        assert(form.count()>1500);
        for(unsigned i=0;i<n;++i)assert((form^seen[i]).count()>450);
        n++;
        std::copy_n(frame.begin(),site.count,reverse.begin());
        const auto animated=render(96,1.45f);
        if(style==10 || (style==11 && !ruin) || style==15)
            assert(site.count!=animated.count || std::memcmp(frame.data(),reverse.data(),site.count*sizeof(Q)));
        // Frozen time and returning to the same position are exact.
        assert(render(96,0).count==site.count);
        assert(!std::memcmp(frame.data(),reverse.data(),site.count*sizeof(Q)));
        frame[site.count-1].flags=97;
        const auto full=render(site.count-1,0);
        assert(full.count==0 && full.deferred==site.count && !full.dropped);
        assert(frame[site.count-1].flags==97);
    }
    std::printf("CELLARS_PASS %u separate forms, individual maximum %u quads\n",n,peak);
}

// Match the original rear wall and foreground air on either side of the
// insertion. The seven game commands must actually reach the new pass.
void layers() {
    std::array<Q,kVistaMaximum> added{};
    for(unsigned id=9;id<=15;++id) {
        const Q cmd{121,422,15,145,.58f,0,float(id),138,0,.13f,.23f,.34f,.25f,0,1,1,kVistaCommand};
        const auto base=drawVitrial(cmd,reverse.data(),800,504,422);
        for(unsigned cap:{1600u,2048u,4096u,8192u}) {
            const auto n=drawVitrial(cmd,frame.data(),cap,504,422);
            vitrial::Sky<Q> s{added.data(),504,422,cmd.x0,384,15,cmd.y1*.00436332313f,
                              cmd.u0,138,.25f,false};
            s.region=id;
            s.quality=cap==1600?1:cap==2048?2:cap==4096?3:4;
            s.limit=cap;
            cellars::draw(s,underways::ink[id-9],15,0);
            assert(s.count>10 && n>base+s.count);
            unsigned index=0;
            while(index<base && !std::memcmp(&frame[index],&reverse[index],sizeof(Q)))++index;
            assert(index>0 && index<base);
            assert(!std::memcmp(&frame[index],added.data(),s.count*sizeof(Q)));
            assert(!std::memcmp(&frame[index+s.count],&reverse[index],(base-index)*sizeof(Q)));
        }
    }
    std::puts("CELLARS_LAYER_PASS 28 real expanded commands, original foreground and rear wall preserved");
}

void inspect(unsigned cap) {
    std::array<float,frames> times{};
    unsigned peak=0,draws=0,hash=2166136261u;
    double pixels=0;
    for(unsigned i=0;i<frames;++i) {
        const unsigned j=i/regions;
        const float w=j%4==0?541.f:j%4==1?1482.f:j%4==2?2304.f:916.f;
        const float h=j%4==0?1199.f:j%4==1?1340.f:j%4==2?890.f:412.f;
        const float d=std::max(w/72,h/60)+.31f*(j%39);
        Q command{float(int(j)-80)*2251.45f,h*.55f,d,float(j*83%1440),.84f,0,
                  float(9+i%regions),float(j*1759%65536),float(j*53),.12f,.3f,.52f,0,0,1,1,kVistaCommand};
        frame[cap].flags=71;
        VistaStats a{};
        const auto start=std::chrono::steady_clock::now();
        const unsigned n=drawVitrial(command,frame.data(),cap,w,h,{},&a);
        const auto delta=std::chrono::steady_clock::now()-start;
        times[i]=std::chrono::duration<float,std::micro>(delta).count();
        assert(n && n<=cap && a.emitted==n && !a.dropped && a.attempted==a.emitted+a.deferred+a.culled);
        assert(cap==800 || !a.deferred);
        assert(frame[cap].flags==71);
        auto pan=command;
        pan.x0-=37;
        drawVitrial(pan,reverse.data(),cap,w,h);
        assert(drawVitrial(command,reverse.data(),cap,w,h)==n);
        assert(!std::memcmp(frame.data(),reverse.data(),n*sizeof(Q)));
        command.bg=.75f;
        assert(drawVitrial(command,reverse.data(),cap,w,h)==n);
        peak=std::max(peak,n);
        draws+=n;
        for(unsigned k=0;k<n;++k) {
            Q q=frame[k];
            assert(!q.flags && q.x1>q.x0 && q.y1>q.y0 && q.x0<w && q.x1>0 && q.y0<h && q.y1>0);
            pixels+=(std::min(w,q.x1)-std::max(0.f,q.x0))*(std::min(h,q.y1)-std::max(0.f,q.y0))/(w*h);
            const auto* bytes=reinterpret_cast<const unsigned char*>(&q);
            for(unsigned z=0;z<sizeof(q);++z)hash=(hash^bytes[z])*16777619u;
            q.ta*=.25f; q.ba*=.25f;
            assert(!std::memcmp(&q,&reverse[k],sizeof(Q)));
        }
    }
    std::sort(times.begin(),times.end());
    std::printf("%u samples %u p50 %.2fus p95 %.2fus average %.1f peak %u fill %.3f digest %08x\n",
                cap,frames,times[frames/2],times[frames*95/100],double(draws)/frames,peak,pixels/frames,hash);
}
}
int main() {
    silhouettes();
    layers();
    for(unsigned cap:{800u,1600u,2048u,4096u,8192u})inspect(cap);
}
