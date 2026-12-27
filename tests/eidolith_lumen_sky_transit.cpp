// SPDX-License-Identifier: Apache-2.0
#include "eidolith_vitrial.hpp"
#include "eidolith_ruins.hpp"
#include <cassert>
#include <array>
#include <cstdio>
#include <limits>
#include <chrono>
using namespace eidolith::lumen;
struct Q {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
static_assert(sizeof(Q)==68);
static_assert(kDeepAllowance<=kVistaBudget);
static unsigned scene(unsigned style,int position,float inverse,Q* out) {
    const float eye=position*.1f-420.0f;
    if(style>=21) {
        Q packet{std::fmod(eye,256.f),15.5f,26,float(position%240),
                 float(style-17),.21f,0,0,0,0,0,0,0,inverse,0,1,kTrailCommand};
        return drawRuin(packet,out,kDeepAllowance,1482,1340);
    }
    Q packet{eye,700,26,float(position%1440),.54f,1,float(style),237,12,0,0,0,0,inverse,0,1,kVistaCommand};
    if(position%2) {
        packet.tg=.14f;packet.tb=.35f;packet.ta=.61f;
        packet.br=float(position%25)/24.f;packet.bb=1.f;
    }
    return drawVitrial(packet,out,kVistaBudget,1482,1340);
}
int main() {
    std::array<Q,2*kVistaBudget+1> out{};
    out.back().flags=127;
    unsigned peak=0,total=0;
    auto start=std::chrono::steady_clock::now();
    for(unsigned style=0;style<24;style++) {
        if(style==6)continue;
        for(int p=0;p<384;p++) {
            int pos=p%48<=24 ? p : (p/48)*96+48-p;
            unsigned n=scene(style,pos,0,out.data());
            unsigned m=scene(style,pos,.25f,out.data()+kVistaBudget);
            assert(n && n==m && n<=kVistaBudget);
            if(style>=21)assert(n<=kDeepAllowance);
            peak=std::max(peak,n);
            for(unsigned i=0;i<n;i++) {
                auto& a=out[i];
                auto& b=out[i+kVistaBudget];
                assert(a.x0==b.x0 && a.y0==b.y0 && a.x1==b.x1 && a.y1==b.y1);
                assert(a.flags==0 && b.flags==0);
                assert(a.ta*.75f==b.ta && a.ba*.75f==b.ba);
            }
            assert(out.back().flags==127);
            ++total;
        }
        assert(!scene(style,1,1.f,out.data()));
        assert(!scene(style,1,-.5f,out.data()));
        assert(!scene(style,1,std::numeric_limits<float>::infinity(),out.data()));
    }
    auto elapsed=std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now()-start).count();
    std::printf("SKY_TRANSIT_PASS %u pairs, peak %u of %u per sky, %.2f us per pair including assertions\n",total,peak,kVistaBudget,double(elapsed)/total);
}