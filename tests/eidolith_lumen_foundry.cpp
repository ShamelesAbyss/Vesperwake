// SPDX-License-Identifier: Apache-2.0
#include "eidolith_wild.hpp"
#include <cassert>
#include <cstdint>
#include <iterator>
#include <cstdio>

using namespace eidolith::lumen;
struct Q {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};

int main() {
    using namespace foundry;
    static_assert(std::size(bodies)==40);
    Q sceneQuad{0,0,1,1,.25f,.125f,.5f,1,1,1,1,1,1,1,1,1,4};
    auto mapped=scene(sceneQuad);
    assert(std::abs(mapped.u0*width-128)<.001f && std::abs(mapped.v1*height-512)<.001f);
    sceneQuad.flags=3;
    assert(scene(sceneQuad).v1==1);
    for (const auto& table:bodies) for (auto i:table) assert(i<std::size(tracks));
    for (const auto& t:tracks) {
        assert(t.count>0 && t.start+t.count*(1u+t.west)<=std::size(cells));
        for (unsigned side=0;side<=t.west;++side) {
            uint32_t ms=0;
            for (unsigned i=0;i<t.count;++i) {
                auto& f=cells[t.start+i+side*t.count];
                assert(f.w && f.h && f.x+f.w<width && f.y+f.h<height && f.y>512);
                assert(f.end>ms);
                assert(&pose(t,side,ms)==&f);
                assert(&pose(t,side,f.end-1)==&f);
                ms=f.end;
            }
            assert(&pose(t,side,ms)==&pose(t,side,t.loop ? 0 : ms-1));
        }
    }
    Playback clock;
    Q out[kAtlasAnimalBudget]{};
    for (int id=4;id<=43;++id) {
        bool changed=false;
        for (int action=0;action<=12;++action) {
            for (float facing:{-1.f,1.f}) {
                Q first{};
                for (int tick=0;tick<330;++tick) {
                    clock.begin();
                    Q q{210,130,24,float(tick%240),float(id),facing,float(action),0,
                        1,0,123,0,0,0,0,3,8};
                    const unsigned count=drawWild(q,out,kAtlasAnimalBudget,420,260,&clock);
                    assert(count>=1 && count<=kAtlasAnimalBudget && out[0].flags==4);
                    assert(out[0].v0>=512.f/height && out[0].v1<1.f);
                    assert(out[0].x1>out[0].x0 && out[0].y1>out[0].y0);
                    if (action==8 || action==9) assert(count>1 && !out[1].flags);
                    if (!tick) first=out[0];
                    else changed|=out[0].u0!=first.u0 || out[0].v0!=first.v0;
                    q.x0=-500;
                    assert(drawWild(q,out,kAtlasAnimalBudget,420,260,&clock)==0);
                }
            }
        }
        assert(changed);
    }
    std::printf("WLD1 body playback verified: %zu tracks, %zu directional poses, 343200 draws\n",
                std::size(tracks), std::size(cells));
}
