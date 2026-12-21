// SPDX-License-Identifier: Apache-2.0
#include "eidolith_vitrial.hpp"
#include <cassert>
#include <cstdio>
#include <limits>
#include <cstring>

using namespace eidolith::lumen;
struct Q {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
static_assert(sizeof(Q)==68);
static_assert(512+1536+400+224+352+3*88+kVistaBudget<=4096);
Q marker(float eye,float ground,float unit,float tick,unsigned seed,bool glass,bool rain,float day) {
    return Q{eye,ground,unit,tick,day,float(rain),float(glass),float(seed),0,0,0,0,0,0,0,1,kVistaCommand};
}
int main() {
    Q out[kVistaBudget+1]{}, replay[kVistaBudget]{};
    out[kVistaBudget].flags=123;
    Q q=marker(23,417,22,64,65535,true,true,.32f);
    assert(!drawVitrial(q,out,kVistaBudget-1,1024,824));
    assert(!drawVitrial(q,static_cast<Q*>(nullptr),kVistaBudget,1024,824));
    assert(!drawVitrial(q,out,kVistaBudget,0,824));
    const auto baseline=drawVitrial(q,out,kVistaBudget,1024,824);
    assert(baseline>280 && baseline<=kVistaBudget);
    q.y1+=36;
    const auto moved=drawVitrial(q,replay,kVistaBudget,1024,824);
    assert(moved!=baseline || std::memcmp(out,replay,sizeof(Q)*baseline)!=0);
    for(float Q::*field:{&Q::x0,&Q::y0,&Q::x1,&Q::y1,&Q::u0,&Q::v0,&Q::u1,&Q::v1,&Q::tr,&Q::ba}) {
        Q broken=q;
        broken.*field=std::numeric_limits<float>::quiet_NaN();
        assert(!drawVitrial(broken,out,kVistaBudget,1024,824));
    }
    for(float bad:{-1.f,1.5f,6.f,21.f,23.f}) {
        auto invalid=q;
        invalid.u1=bad;
        assert(!drawVitrial(invalid,out,kVistaBudget,1024,824));
    }
    unsigned cases=0, peak=0;
    for(unsigned style:{0,1,2,3,4,5,7,8,9,10,11,12,13,14,15,16,17,18,19,20}) for(unsigned s=0;s<128;s++) for(unsigned i=0;i<96;i++){
        const float w= i%3==0 ? 541.f : i%3==1 ? 1482.f : 2304.f;
        const float h= i%3==0 ? 1199.f : i%3==1 ? 1340.f : 890.f;
        auto record=marker((int(s)-64)*871.5f,h*(.22f+.008f*i),14.f+.58f*i,
                           float((s*443+i*17)%1440),(s*101+i*29)%65536,i%4!=0,i%2==0,i*.01f);
        record.u1=float(style);
        record.tr=(int(i)-47)*11.1f;
        const unsigned n=drawVitrial(record,out,kVistaBudget,w,h);
        if(n==kVistaBudget)std::fprintf(stderr,"saturated style %u seed %u i %u\n",style,s,i);
        assert(n>0 && n<kVistaBudget && out[kVistaBudget].flags==123);
        assert(n==drawVitrial(record,replay,kVistaBudget,w,h));
        assert(std::memcmp(out,replay,n*sizeof(Q))==0);
        for(unsigned j=0;j<n;j++){
            const auto& a=out[j];
            assert(a.x0<a.x1 && a.y0<a.y1 && a.x1>0 && a.x0<w && a.y1>0 && a.y0<h);
            assert(a.flags==0);
            for(float c:{a.tr,a.tg,a.tb,a.ta,a.br,a.bg,a.bb,a.ba})assert(c>=0 && c<=1);
        }
        if(n>peak)peak=n;
        cases++;
    }
    std::printf("VITRIAL_SKY_PASS %u cases, peak %u/%u\n",cases,peak,kVistaBudget);
    return 0;
}
