// SPDX-License-Identifier: Apache-2.0
#include "eidolith_wild.hpp"
#include "eidolith_arsenal.hpp"
#include <vector>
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
    static_assert(width==1792 && height==2048);
    std::vector<uint8_t> page(width * height * 4u, 0xa5);
    arsenal::upload<width,height>(page.data());
    size_t written=0;
    for (unsigned y=0; y<height; ++y) for (unsigned x=0; x<width; ++x) {
        const auto* p=page.data()+(y*width+x)*4u;
        const bool inside=y<512 && x>=512;
        if (inside && written<std::size(arsenal::ink) &&
            (arsenal::ink[written]>>12)==y*arsenal::shelf+(x-512)) {
            const auto v=arsenal::ink[written++];
            assert(p[0]==((v>>8)&15)*17 && p[1]==((v>>4)&15)*17 &&
                   p[2]==(v&15)*17 && p[3]==255);
        } else {
            assert(p[0]==0xa5 && p[1]==0xa5 && p[2]==0xa5 && p[3]==0xa5);
        }
    }
    assert(written==std::size(arsenal::ink) && written>20000);
    Q equipment{0,0,1,1,3.5f,0,1,1,1,1,1,1,1,1,1,1,4};
    const auto mirrored=scene(equipment);
    assert(mirrored.u0==1 && mirrored.u1*width==512 && mirrored.v1*height==512);
    std::printf("ARSENAL_PAGE_PASS %zu texels in %ux%u, scene and bodies untouched\n",written,width,height);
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
    static_assert(std::size(bosses)==10);
    for (const auto& row:bosses) for (auto i:row) assert(i<std::size(tracks));
    for (unsigned id=1;id<=10;++id) {
        for (unsigned phase=1;phase<=5;++phase) for (int wave:{-1,1}) {
            for (unsigned tick=0;tick<300;++tick) {
                clock.begin();
                Q q{10,15,110,115,0,0,1,1,1,.8f,.6f,1,float(id),float(phase),
                    float(wave)*float(299-tick),float(wave)*float(1+tick%240),14};
                assert(clock.duel(q) && q.flags==4);
                assert(q.u0>0 && q.u1<=1.f && q.v0>512.f/height && q.v1<1.f);
                assert(q.x1>q.x0 && q.y1>q.y0 && q.br==q.tr && q.ba==1.f);
            }
        }
    }
    Q malformed{};
    assert(!clock.duel(malformed));
    malformed.br=std::nanf("");
    assert(!clock.duel(malformed));
    static_assert(std::size(market)==2);
    assert(!clock.keeper(malformed));
    for (unsigned role=0;role<=1;++role) for (unsigned mode=0;mode<3;++mode) {
        const auto& t=tracks[market[role][mode]];
        assert(t.count==6 && t.west);
        for (float dir:{-1.f,1.f}) {
            Playback counter;
            unsigned poses=0;
            for (unsigned step=0;step<300;++step) {
                counter.begin();
                Q q{140,120,20,float((231+step)%240),float(role),dir,float(mode),1,1,1,1,1,1,1,1,1,15};
                Q invalid=q;
                invalid.u1=std::nanf("");
                assert(!counter.keeper(invalid));
                invalid=q;
                invalid.u0=2;
                assert(!counter.keeper(invalid));
                assert(counter.keeper(q) && q.flags==4);
                assert(q.x0<140 && q.x1>140 && q.y0>75 && q.y0<96 && q.y1>=120 && q.y1<126);
                for (unsigned i=0;i<t.count;++i) {
                    const auto& f=cells[t.start+(dir<0 ? t.count : 0)+i];
                    if (q.u0==float(f.x)/width && q.v0==float(f.y)/height) poses|=1u<<i;
                }
                if (!t.loop && step>120) {
                    const auto& f=pose(t,dir<0,duration(t));
                    assert(q.u0==float(f.x)/width && q.v0==float(f.y)/height);
                }
            }
            assert(poses==63);
        }
    }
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
    std::printf("Foundry playback verified: %zu tracks, %zu poses, 343200 visitors, 30000 duels, 3600 market draws\n",
                std::size(tracks), std::size(cells));
}
