// SPDX-License-Identifier: Apache-2.0
#include "eidolith_beds.hpp"
#include <cassert>
#include <cmath>
#include <cstdio>
#include <initializer_list>
using namespace eidolith::lumen;
struct Quad {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
int main() {
    for (int i = -1; i < 240; ++i) {
        const auto b = beds::unpack(i);
        assert(b.tile == i && !b.contact && b.material == 0);
    }
    for (bool lip : {false,true}) for (float day : {0.f,.5f,1.f}) {
        float last = 0;
        for (unsigned lvl=0; lvl<=15; ++lvl) {
            const float value = beds::shade(true,lvl,day,lip);
            assert(value > last && value <= 1.f);
            // Include Lanternfen's deepest, darkest foreground wash.
            assert(value * (1.f-32.f/255.f) > .54f);
            assert(value == beds::shade(true,lvl,1.f-day,lip));
            const float surface = beds::shade(false,lvl,day,lip);
            assert(surface >= .72f && surface <= 1.f);
            last = value;
        }
        assert(last == 1.f && beds::shade(true,0,day,lip) < .75f);
    }
    for (unsigned code=0; code<8; ++code) {
        Quad q{}; q.ta=.7f; q.ba=.4f;
        beds::reflect(q,code);
        assert(q.ta==.7f && q.ba==.4f);
        if (!code) assert(q.tr==0 && q.tb==0);
        else if (code<4) assert(q.tr>q.tb && q.br<q.tr);
        else assert(q.tr<q.tb && q.bb<q.tb);
    }
    for (unsigned i=1; i<=15; ++i) {
        const auto water = beds::unpack(int(0x6100u | (239+i)));
        assert(water.tile==-1 && water.material==1 && water.fill==i);
        Quad box{}; box.x1=15; box.y1=15;
        Quad q[3]{};
        assert(beds::illuminate(water,box,q,2,.5f)==2);
        assert(std::fabs(q[0].y0-(15-i))<.001f && q[1].y1<=15.f && !q[2].x1);
    }
    unsigned seen = 0;
    for (int i = -1; i < 240; ++i) for (unsigned m = 0; m < 32; ++m)
    for (unsigned contact : {0u,1u}) for (unsigned limit : {0u,1u,2u}) {
        auto b = beds::unpack(0x4000 | (contact << 13) | (m << 8) | (i&255));
        assert(b.tile == i && b.material == m && b.contact == (contact == 1));
        Quad base{-8,0,16,23,0,0,0,0,1,1,1,1,1,1,1,1,1u};
        Quad marks[3]{};
        auto n = beds::illuminate(b,base,limit ? marks : nullptr,limit,.24f);
        assert(n <= limit && marks[n].x1 == 0 && n <= (i < 0 ? 2u : 1u));
        for (unsigned j = 0; j < n; ++j) {
            const auto &q = marks[j];
            assert(q.x0 >= base.x0 && q.y0 >= base.y0 && q.x1 <= base.x1 && q.y1 <= base.y1);
            assert(q.x1 > q.x0 && q.y1 > q.y0 && std::isfinite(q.tr) && q.flags == 0);
        }
        if(n) seen |= 1u << m;
    }
    assert(seen == (0xffffffffu ^ 1u ^ (1u << 10)));
    std::puts("32 material codes, 241 atlas positions, 2 contacts and 3 limits passed");
}
