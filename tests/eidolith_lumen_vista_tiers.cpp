// SPDX-License-Identifier: Apache-2.0
#include "eidolith_vitrial.hpp"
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
constexpr unsigned tiers[]={800,1600,2048,4096,8192};
constexpr unsigned scenes=20*24;
static std::array<Q,kVistaMaximum*2+1> pair{},copy{};
struct Shot {
    Q cmd{};
    float w,h;
    std::array<uint8_t,128*128> roof{};
    karst::Exposure field{};
    explicit Shot(unsigned n) {
        const unsigned id=n/24;
        const unsigned i=n%24;
        w=i%3==0 ? 541 : i%3==1 ? 1482 : 2304;
        h=i%3==0 ? 1199 : i%3==1 ? 1340 : 890;
        const auto span=std::max(w/74,h/58);
        const float u=std::max(span,11.f+2.35f*i);
        const int cols=int(w/u)+4,rows=int(h/u)+4;
        for(int r=0;r<rows;r++)for(int x=0;x<cols;x++)
            if(r>rows/2+(x/3)%4)roof[r*cols+x]=128;
        field={roof.data(),std::size_t(rows*cols),cols,rows,-1.32f*u,-1.83f*u};
        cmd={float(int(i)-12)*4517.625f,h*(.31f+.026f*i),u,float((i*97)%1440),i/24.f,float(i%2),
             float(id<6?id:id+1),float((i*1759)%65536),float(i*13),.36f,.52f,.33f,
             float(i%7)/6,0,1,1,kVistaCommand};
    }
    unsigned draw(unsigned cap,Q* out,VistaStats* stats=nullptr,bool fade=false) const {
        auto q=cmd;
        if(fade)q.bg=.5f;
        return drawVitrial(q,out,cap,w,h,field,stats);
    }
};

// Cross-check the constant-pitch estimate against a reference search.
void roofProjection() {
    std::array<uint8_t,128*4> field{};
    for(int x=0;x<128;x++)for(int y=(x*7)%4;y<4;y++)field[y*128+x]=128;
    for(float width : {1.f,1.5f,8.7f,34.101f,173.17f,2048.f})
    for(float x0 : {-20000000.f,-1421.57f,-.57f,0.f,143.828f,20000000.f}) {
        karst::Roof roof;
        assert(roof.project({field.data(),field.size(),128,4,x0,6.45f},width,16384));
        for(float cut:roof.cuts)for(float bias : {-1.f,0.f,1.f})
        for(float span : {1.f,10.f,76.f}) {
            const float l=cut+bias,r=l+span;
            auto at=std::upper_bound(roof.cuts.begin(),roof.cuts.end(),l);
            int first=int(at-roof.cuts.begin())-1;
            float expected=16384;
            if(first>=0 && first<roof.columns && r<=roof.cuts[roof.columns]) {
                expected=roof.deep[first];
                for(int j=first+1;j<roof.columns && roof.cuts[j]<r;++j)
                    expected=std::max(expected,roof.deep[j]);
            }
            assert(expected==roof.below(l,r,16384));
        }
    }
}

void pressure() {
    Q buffer[3]{};
    buffer[2].flags=872;
    vitrial::Sky<Q> v{buffer,100,100,0,80,10,0,.5f,0,0,false};
    v.limit=2;
    auto stroke=[&](float x){v.bar(x,3,x+2,43,0xffffffffu);};
    v.group([&]{stroke(-10);stroke(1);stroke(5);stroke(9);});
    assert(v.count==0 && v.dropped==0 && v.deferred==3 && v.culled==1);
    v.group([&]{stroke(17);stroke(19);});
    stroke(21);
    assert(v.count==2 && v.dropped==1 && v.deferred==3 && v.culled==1);
    assert(buffer[0].x0==17 && buffer[1].x0==19 && buffer[2].flags==872);
}

void sweep() {
    roofProjection();
    pressure();
    std::array<unsigned,5> peak{};
    unsigned crossed=0,withheld=0;
    for(unsigned n=0;n<scenes;++n) {
        Shot frame(n);
        unsigned prior=0;
        for(unsigned j=0;j<5;++j) {
            const auto cap=tiers[j];
            pair[cap].flags=314;
            VistaStats a{},b{};
            const auto count=frame.draw(cap,pair.data(),&a);
            assert(count>0 && count<=cap && pair[cap].flags==314);
            assert(a.emitted==count && a.dropped==0 && a.attempted==count+a.deferred+a.culled);
            if(j==0)withheld+=a.deferred;
            else assert(!a.deferred);
            assert(count>=prior);
            prior=count;
            peak[j]=std::max(peak[j],count);
            if(count>800)++crossed;
            // Run a different camera first, then reverse to the initial view.
            Shot turn((n+241)%scenes);
            turn.draw(cap,copy.data());
            assert(frame.draw(cap,copy.data(),&b)==count);
            assert(!std::memcmp(copy.data(),pair.data(),count*sizeof(Q)));
            assert(a.attempted==b.attempted && a.deferred==b.deferred && a.culled==b.culled);
            // The second vista in a transition has its own exact allowance.
            pair[cap*2].flags=315;
            assert(frame.draw(cap,pair.data()+cap,nullptr,true)==count);
            assert(pair[cap*2].flags==315);
            for(unsigned i=0;i<count;++i) {
                const auto& e=pair[i];
                assert(e.flags==0 && e.x1>e.x0 && e.y1>e.y0 && e.x1>0 && e.y1>0 && e.x0<frame.w && e.y0<frame.h);
                auto f=e;
                f.ta*=.5f; f.ba*=.5f;
                assert(!std::memcmp(&f,&pair[i+cap],sizeof(Q)));
            }
        }
        const auto cap=800+(n*131u)%7393;
        pair[cap].flags=317;
        VistaStats budget{};
        const auto size=frame.draw(cap,pair.data(),&budget);
        assert(size<=cap && pair[cap].flags==317 && budget.emitted==size && !budget.dropped);
    }
    assert(crossed>0 && withheld>0);
    Shot frame(27);
    VistaStats invalid{1,2,3,4,5};
    assert(frame.draw(799,pair.data(),&invalid)==0);
    assert(!invalid.attempted && !invalid.emitted && !invalid.dropped && !invalid.deferred && !invalid.culled);
    const auto max=frame.draw(kVistaMaximum,pair.data());
    assert(frame.draw(~0u,copy.data())==max && !std::memcmp(pair.data(),copy.data(),sizeof(Q)*max));
    std::printf("VISTA_TIERS_PASS %u paired scenes, peaks %u %u %u %u %u, %u above 800\n",
                scenes*5,peak[0],peak[1],peak[2],peak[3],peak[4],crossed);
}

// --bench compares one command at the same geometry and climate for every tier.
// Workload includes writing the records. Hashing and setup are outside timing.
void measure(unsigned cap) {
    std::array<double,scenes*5> times{};
    unsigned peak=0, digest=2166136261u;
    VistaStats sum{};
    double area=0;
    for(unsigned round=0;round<=5;++round)for(unsigned n=0;n<scenes;++n) {
        Shot frame(n);
        VistaStats stats{};
        const auto t=std::chrono::steady_clock::now();
        const auto count=frame.draw(cap,pair.data(),&stats);
        const auto elapsed=std::chrono::steady_clock::now()-t;
        if(round)times[(round-1)*scenes+n]=std::chrono::duration<double,std::micro>(elapsed).count();
        if(round!=1)continue;
        peak=std::max(peak,count);
        sum.attempted+=stats.attempted;
        sum.emitted+=count;
        sum.dropped+=stats.dropped;
        sum.deferred+=stats.deferred;
        sum.culled+=stats.culled;
        for(unsigned i=0;i<count;++i) {
            const Q& q=pair[i];
            area+=(std::min(q.x1,frame.w)-std::max(0.f,q.x0))*(std::min(q.y1,frame.h)-std::max(0.f,q.y0))/(frame.w*frame.h);
            auto data=reinterpret_cast<const unsigned char*>(&q);
            for(unsigned j=0;j<sizeof(Q);++j)digest=(digest^data[j])*16777619u;
        }
    }
    std::sort(times.begin(),times.end());
    std::printf("%u cap, us p50 %.2f p95 %.2f p99 %.2f worst %.2f, avg %.1f peak %u, area %.3f, totals %u attempted %u emitted %u dropped %u deferred %u culled, digest %08x\n",
        cap,times[times.size()/2],times[times.size()*95/100],times[times.size()*99/100],times.back(),
        double(sum.emitted)/scenes,peak,area/scenes,sum.attempted,sum.emitted,sum.dropped,sum.deferred,sum.culled,digest);
}
}
int main(int argc,char** argv) {
    if(argc==2 && !std::strcmp(argv[1],"--bench")) {
        for(auto tier:tiers)measure(tier);
    } else sweep();
}
