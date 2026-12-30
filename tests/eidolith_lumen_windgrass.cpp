// SPDX-License-Identifier: Apache-2.0
#include "eidolith_vitrial.hpp"
#include <array>
#include <cassert>
#include <cstdio>

using namespace eidolith::lumen;
namespace {
struct Q {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
static_assert(sizeof(Q)==68);
struct View { float w,h,base,pitch; };

// The slope below the starting hill can reveal the full-width Windgrass
// backing. Check the emitted command 11 quads, including during a handoff.
void check(View view,float eye,float offset,float inverse,float rain) {
    const float base=view.base+offset;
    const Q sky{eye,base,view.pitch,183,.54f,rain,2,142,0,.32f,.55f,.67f,
                rain,inverse,1,1,kVistaCommand};
    std::array<Q,kVistaBudget+1> out{};
    out.back().flags=283;
    const unsigned n=drawVitrial(sky,out.data(),kVistaBudget,view.w,view.h);
    assert(n>0 && n<kVistaBudget && out.back().flags==283);
    unsigned joins=0;
    for(unsigned i=1;i<n;i++) {
        const Q& fill=out[i];
        if(fill.x0!=0 || fill.x1!=view.w || fill.y0!=std::floor(base) || fill.y1!=view.h)
            continue;
        const Q& mist=out[i-1];
        assert(mist.x0==0 && mist.x1==view.w && mist.y1==fill.y0 && mist.y0<mist.y1);
        assert(mist.ta==0 && mist.ba==fill.ta && fill.ta==1.f-inverse);
        assert(mist.br==fill.tr && mist.bg==fill.tg && mist.bb==fill.tb);
        ++joins;
    }
    assert(joins==1);
}
}

int main() {
    // Field bounds exclude Android insets. Include camera positions on
    // either side of a whole-pixel crossing at each display size.
    constexpr View views[]={{540,1132,583,32},{988,966,513,36.5f},
                            {1482,1340,754,40},{1920,1280,682,48}};
    unsigned cases=0;
    for(auto view:views)for(float eye:{-7.625f,0.f,13.375f})
        for(float offset:{-.125f,0.f,.125f,.875f})for(float inverse:{0.f,.25f,.75f})
            for(float rain:{0.f,1.f}) {
                check(view,eye,offset,inverse,rain);
                ++cases;
            }
    std::printf("WINDGRASS_MIST_PASS %u joins\n",cases);
}
