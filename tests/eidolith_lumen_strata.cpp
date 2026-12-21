// SPDX-License-Identifier: Apache-2.0
#include "eidolith_strata.hpp"

#include <array>
#include <cassert>
#include <chrono>
#include <cstdio>
#include <limits>
#include <set>

using namespace eidolith::lumen;
namespace rock = eidolith::lumen::strata;
struct Quad {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};

int main() {
    int h=rock::head;
    std::vector<uint8_t> atlas(rock::width*h*4u,87);
    rock::append(atlas,rock::width-1,h);
    assert(h==rock::head);
    const auto start=std::chrono::steady_clock::now();
    rock::append(atlas,rock::width,h);
    const auto stop=std::chrono::steady_clock::now();
    assert(h==rock::height && atlas.size()==rock::height*rock::width*4u);
    for (int i=0; i<rock::width*rock::head*4; ++i) assert(atlas[i]==87);
    auto second=atlas;
    rock::append(atlas,rock::width,h);
    assert(atlas==second);
    h=rock::head;
    second.resize(rock::width*h*4u);
    rock::append(second,rock::width,h);
    assert(atlas==second);

    std::set<int> assigned;
    std::set<uint32_t> palette;
    rock::Clock clock{};
    clock.accept(Quad{-51,-14,327,0,0,0,0,0,0,0,0,0,0,0,0,0,12});
    assert(clock.tick==327 && clock.top==uint32_t(-14));
    Quad invalid{};
    invalid.x0=std::numeric_limits<float>::quiet_NaN();
    clock.accept(invalid);
    invalid.x0=0; invalid.x1=1440;
    clock.accept(invalid);
    assert(clock.tick==327 && clock.top==uint32_t(-14));
    unsigned cases=0;
    for (int m=1; m<=31; ++m) {
        const bool animated=rock::cycle(m)>=0;
        uint32_t pigment=0;
        for (int mask=0; mask<16; ++mask) {
            const int16_t raw=int16_t(0x4000|(m<<8)|((m==1 || (m>=24 && m<=27)) ? 255 : 120));
            std::vector<int16_t> ids(9,-1);
            ids[4]=raw;
            if (mask&1) ids[1]=raw;
            if (mask&2) ids[5]=raw;
            if (mask&4) ids[7]=raw;
            if (mask&8) ids[3]=raw;
            const auto face=rock::neighbors(ids,1,1,3,3,m);
            assert(face.mask==mask && face.open==!(mask&1));
            assert(face.unsupported==!(mask&4));
            assert(rock::natural(beds::unpack(raw)));
            assert(!rock::natural({144,unsigned(m),false}));
            assert(!rock::natural({191,unsigned(m),false}));
            assert(!rock::natural({240,unsigned(m),false}));
            for (int frame=0; frame<(animated ? 8 : 3); ++frame) {
                const int image=rock::slot(m,frame,mask);
                assert(image>=0 && image<rock::sprites);
                const bool unique=assigned.insert(image).second;
                assert(unique==((mask&~rock::keep(m))==0));
                for (int y=0; y<16; ++y) for (int x=0; x<16; ++x) {
                    const int i=rock::pixelIndex(image,x,y);
                    assert(atlas[i+3]>0);
                    if (!animated || m==2) assert(atlas[i+3]==255);
                    else assert(atlas[i+3]<255);
                    // Compare every packed row, including deduplicated
                    // motion frames, to the direct per-pixel reference.
                    const int crest=int(rock::mix(uint32_t(m*139+frame*331+x/2))%3u);
                    const auto p=animated ? rock::moving(m,frame,mask,x,y) :
                        rock::erode(rock::solid(m,frame,mask,x,y),crest,mask,x,y);
                    assert(atlas[i]==uint8_t(p.rgb>>16) && atlas[i+1]==uint8_t(p.rgb>>8));
                    assert(atlas[i+2]==uint8_t(p.rgb) && atlas[i+3]==p.alpha);
                    pigment=pigment*31u+uint32_t(atlas[i])*11u+uint32_t(atlas[i+1])*3u+atlas[i+2];
                }
                for (unsigned level=0; level<=15; ++level) {
                    rock::Clock a{clock.left,clock.top,unsigned(frame)*5u};
                    rock::Clock b{clock.left+3,clock.top+8,unsigned(frame)*5u};
                    const int id=rock::motif(a,17,22,m,mask);
                    assert(id==rock::motif(b,14,14,m,mask));
                    if (!animated) {
                        b.tick+=5;
                        assert(id==rock::motif(b,14,14,m,mask));
                    }
                    Quad q{}; q.x1=q.y1=15;
                    rock::paint(q,a,17,22,beds::unpack(raw),face,beds::shade(true,level,.31f),level&7u);
                    assert(q.flags==1 && q.ta==1 && q.ba==1);
                    assert(q.tr>=.4f && q.tr<=1 && q.bb>=.4f && q.bb<=1);
                    assert(q.u0>=0 && q.u1<=1 && q.u1>q.u0);
                    assert(q.v0>float(rock::head)/rock::height && q.v1<=1 && q.v1>q.v0);
                    ++cases;
                }
            }
        }
        assert(palette.insert(pigment).second);
    }
    assert(assigned.size()==rock::sprites && palette.size()==31);
    const auto clipped=rock::neighbors({0x4401},0,0,1,1,4);
    assert(!clipped.open && !clipped.wet && clipped.mask==15);
    assert(rock::neighbors({0x4401,0x41ff},0,0,2,1,4).wet);
    assert(!rock::neighbors({0x4401,0x41f0},0,0,1,2,4).wet);
    for (unsigned fill=1; fill<=15; ++fill) {
        Quad q{}; q.x1=q.y1=15;
        rock::paint(q,clock,0,0,beds::unpack(int(0x4100u|(239u+fill))),{15,true,false},1,3);
        assert(std::abs(q.y0-float(15-fill))<.001f && q.y1==15);
        assert(std::abs((q.v1-q.v0)*rock::height-(16*fill/15.f-.1f))<.001f);
    }
    for (int tile=0; tile<144; ++tile) {
        Quad a{},b{};
        rock::paint(a,{},0,0,{tile,7,false},{14,false,true},1,0);
        rock::paint(b,{},46,62,{tile,7,false},{14,false,true},1,0);
        assert(a.u0==b.u0 && a.v0==b.v0);
    }
    for(int x=-13;x<=13;++x) for(int y=-13;y<=13;++y) {
        const rock::Clock corner{uint32_t(x),uint32_t(y),0};
        const rock::Clock pan{uint32_t(x-14),uint32_t(y-3),0};
        Quad top{},below{},other{};
        const auto water=beds::Bed{-1,1,true};
        rock::paint(top,corner,0,0,water,{14,false,true,false},1,0);
        rock::paint(below,corner,0,1,water,{15,false,false,false},1,0);
        rock::paint(other,pan,14,4,water,{15,false,false,false},1,0);
        assert(top.br==below.tr && top.bg==below.tg && top.bb==below.tb);
        assert(other.tr==below.tr && other.bg==below.bg && other.u0==below.u0 && other.v0==below.v0);
        assert(std::abs(rock::stain(uint32_t(x),uint32_t(y))-
            rock::stain(uint32_t(x+1),uint32_t(y)))<=.25001f);
    }
    Quad supported{},fall{};
    rock::paint(supported,clock,3,2,{-1,1,true},{10,false,true,false},1,0);
    rock::paint(fall,clock,3,2,{-1,1,true},{10,false,true,true},1,0);
    assert(fall.u0!=supported.u0 || fall.v0!=supported.v0);
    for (int f=0; f<3; ++f) {
        assert(rock::seam(0,8,f,8)==0 && rock::seam(15,8,f,2)==0);
        assert(rock::seam(8,0,f,1)==0 && rock::seam(8,15,f,4)==0);
    }
    std::printf("STRATA_PASS %u paint cases, %d sprites, %d added bytes, host page %.2f ms\n",
        cases,rock::sprites,(rock::height-rock::head)*rock::width*4,
        std::chrono::duration<double,std::milli>(stop-start).count());
}
