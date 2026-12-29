// SPDX-License-Identifier: Apache-2.0
// Compile as C++17 with app/src/main/cpp on the include path.
#include "eidolith_vitrial.hpp"
#include <array>
#include <cassert>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <limits>

namespace {
using namespace eidolith::lumen;
struct Q {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
static_assert(sizeof(Q)==68);
std::array<Q,kVistaMaximum+1> first{},second{};

void fixture() {
    // Word 14 is a single exactly represented BW integer. Legacy 0 and
    // 1 retain their original roles. A restored garden must have shelter.
    Q q{87,282,15,145,.58f,0,3,541,0,.13f,.23f,.34f,.25f,0,1,1,kVistaCommand};
    for(float junk:{-1.f,2.f,65535.f,float(0x425700),float(0x4257f8),float(0x4257f1)+.5f,
                    float(0x425800),std::numeric_limits<float>::quiet_NaN()}) {
        q.bb=junk;
        assert(!drawVitrial(q,first.data(),4096,504,422));
    }
    q.u1=17;
    q.bb=float(0x4257f2);
    assert(!drawVitrial(q,first.data(),4096,504,422));
    q.u1=0; // Lanternfen already owns the atlas moon and sky. Decor only.
    assert(!drawVitrial(q,first.data(),800,504,422));
    std::array<unsigned,12> hashes{};
    unsigned index=0;
    for(unsigned mode:{0u,1u,2u,3u,4u,5u,6u,7u,12u,13u,14u,15u}) {
        q.bb=float(0x4257f0u+mode);
        const auto n=drawVitrial(q,first.data(),8192,504,422);
        assert(n && n<=192);
        unsigned hash=2166136261u;
        const auto data=reinterpret_cast<const unsigned char*>(first.data());
        for(unsigned k=0;k<n*sizeof(Q);++k) hash=(hash^data[k])*16777619u;
        for(unsigned i=0;i<index;i++)assert(hash!=hashes[i]);
        hashes[index++]=hash;
        // A quiet pose repeats exactly. Animation is attached to the
        // supplied clock alone and never advances on a paused frame.
        q.y1=0;
        const auto m=drawVitrial(q,second.data(),8192,504,422);
        assert(m && (m!=n || std::memcmp(first.data(),second.data(),n*sizeof(Q))));
        assert(drawVitrial(q,first.data(),8192,504,422)==m);
        assert(!std::memcmp(first.data(),second.data(),m*sizeof(Q)));
        q.y1=145;
    }
    std::printf("BW_SKY distinct cases %u\n",index);
}

// Replay the two live command-11 projections at a regional boundary.
// Strip the untagged panorama without using a private test-only projector.
unsigned station(Q q,unsigned cap,float w,float h,Q* out) {
    const auto n=drawVitrial(q,first.data(),cap,w,h);
    q.bb=1;
    const auto old=q.u1==0?0:drawVitrial(q,second.data(),cap,w,h);
    unsigned matched=0,added=0;
    for(unsigned i=0;i<n;++i) {
        if(matched<old && !std::memcmp(&first[i],&second[matched],sizeof(Q)))++matched;
        else {
            assert(added<192);
            out[added++]=first[i];
        }
    }
    assert(matched==old && added);
    return added;
}

void sharedStation() {
    std::array<Q,192> anchor{},layer{};
    unsigned pairs=0;
    for(unsigned cap:{1600u,2048u,4096u,8192u})for(int j=0;j<32;++j) {
        const float w=j%2?1200.f:988.f,h=j%2?700.f:868.f;
        const float u=j%2?28.f:39.f;
        const float eye=(j-16)*22.375f;
        for(unsigned form:{0u,1u,2u,3u,14u,15u})for(bool cave:{false,true}) {
            // ClassicVista.landscape clamps the coastal datum while
            // inland records follow the camera all the way to the lip.
            const float base=h*(j%3==0?.09f:j%3==1?.58f:.94f);
            Q q{eye,cave?h:base,u,float(j*31),.58f,0,cave?9.f:0.f,541,0,
                .13f,.23f,.34f,.25f,0,float(0x4257f0u+form),1,kVistaCommand};
            const auto count=station(q,cap,w,h,anchor.data());
            const auto last=cave?15u:8u;
            for(unsigned id=cave?10u:1u;id<=last;++id) {
                if(id==6)continue;
                q.u1=float(id);
                if(id==7 || id==8)q.y0=std::clamp(base,.14f*h,.85f*h);
                q.bg=.375f;
                const auto n=station(q,cap,w,h,layer.data());
                assert(n==count);
                for(unsigned i=0;i<n;++i) {
                    Q expected=anchor[i];
                    expected.ta*=.625f; expected.ba*=.625f;
                    assert(!std::memcmp(&expected,&layer[i],sizeof(Q)));
                }
                ++pairs;
            }
            if(form==2 || form==14) {
                // The local owner of a contested gate can change on a
                // single step. Light follows that owner, masonry does not.
                q.bb+=1;
                q.bg=0;
                const auto n=station(q,cap,w,h,layer.data());
                assert(n==count);
                bool changed=false;
                for(unsigned i=0;i<n;++i) {
                    assert(!std::memcmp(&anchor[i],&layer[i],4*sizeof(float)));
                    changed|=std::memcmp(&anchor[i],&layer[i],sizeof(Q))!=0;
                }
                assert(changed);
            }
        }
    }
    std::printf("BW_STATION_PASS %u registered panorama pairs\n",pairs);
}

void sweep(unsigned cap) {
    constexpr unsigned styles[]={0,1,2,3,4,5,7,8,9,10,11,12,13,14,15};
    constexpr unsigned shots=15*72;
    std::array<float,shots> elapsed{},plain{};
    unsigned i=0,peak=0,added=0,changed=0,base=0;
    for(auto style:styles)for(unsigned j=0;j<72;++j) {
        const float w=j%4==0?541.f:j%4==1?1482.f:j%4==2?2304.f:916.f;
        const float h=j%4==0?1199.f:j%4==1?1340.f:j%4==2?890.f:412.f;
        const float d=std::max(w/70,h/57)+.44f*(j%43);
        Q cmd{float(int(j)-36)*613.75f,h*.58f,d,float(j*83%1440),j/72.f,float(j%2),float(style),
              float(j*1759%65536),float(j*53),.12f,.3f,.52f,float(j%8)/8,0,1,1,kVistaCommand};
        const auto start=std::chrono::steady_clock::now();
        const auto old=style?drawVitrial(cmd,second.data(),cap,w,h):0;
        const auto stop=std::chrono::steady_clock::now();
        base+=old;
        cmd.bb=float(0x4257f0u+(j%4)+(j%3==0?12:j%3==1?4:0));
        VistaStats stats{};
        first[cap].flags=71;
        const auto t=std::chrono::steady_clock::now();
        const auto n=drawVitrial(cmd,first.data(),cap,w,h,{},&stats);
        elapsed[i]=std::chrono::duration<float,std::micro>(std::chrono::steady_clock::now()-t).count();
        plain[i++]=std::chrono::duration<float,std::micro>(stop-start).count();
        assert(n<=cap && n==stats.emitted && !stats.dropped && !stats.deferred);
        assert(first[cap].flags==71 && stats.attempted==stats.emitted+stats.culled);
        if(cap==800)assert(n==old && !std::memcmp(first.data(),second.data(),n*sizeof(Q)));
        else {
            // Tagged apart from the new silhouettes, the original sky,
            // regional weather and foreground stay byte-for-byte intact.
            if(n<=old||n-old>192)std::fprintf(stderr,"BW error cap=%u j=%u style=%u n=%u old=%u\n",cap,j,style,n,old);
            assert(n>old && n-old<=192);
            unsigned matched=0;
            for(unsigned k=0;k<n && matched<old;++k)
                if(!std::memcmp(&first[k],&second[matched],sizeof(Q)))++matched;
            assert(matched==old);
            ++changed;
        }
        peak=std::max(peak,n);
        added+=n-old;
        auto turn=cmd;
        turn.x0-=39.f;
        drawVitrial(turn,second.data(),cap,w,h);
        assert(drawVitrial(cmd,second.data(),cap,w,h)==n);
        assert(!std::memcmp(first.data(),second.data(),n*sizeof(Q)));
        cmd.bg=.5f;
        assert(drawVitrial(cmd,second.data(),cap,w,h)==n);
        for(unsigned k=0;k<n;++k) {
            Q q=first[k];
            assert(q.x1>q.x0 && q.y1>q.y0 && q.x0<w && q.x1>0 && q.y0<h && q.y1>0 && !q.flags);
            q.ta*=.5f;q.ba*=.5f;
            assert(!std::memcmp(&q,&second[k],sizeof(Q)));
        }
    }
    std::sort(plain.begin(),plain.end());
    std::sort(elapsed.begin(),elapsed.end());
    std::printf("BW_SKY %u %u samples changed %u, peak %u, average %.1f + %.1f, p50 %.2f/%.2fus p95 %.2f/%.2fus\n",
        cap,i,changed,peak,double(base)/i,double(added)/i,plain[i/2],elapsed[i/2],plain[i*95/100],elapsed[i*95/100]);
}
}
int main() {
    fixture();
    sharedStation();
    for(unsigned cap:{800u,1600u,2048u,4096u,8192u})sweep(cap);
}
