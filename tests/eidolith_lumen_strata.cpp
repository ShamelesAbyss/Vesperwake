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

static void kiln() {
    const auto lava=int16_t(0x42c3);
    const auto crust=int16_t(0x5cc3);
    const auto dim=beds::shade(true,0,0);
    const auto stone=beds::unpack(crust);
    const auto flow=beds::unpack(lava);
    const std::array<int,4> sides{1,5,7,3};
    for (int m : {9,19,28}) for (int side:sides) {
        const auto base=int16_t(0x4000|(m<<8)|195);
        std::vector<int16_t> map(9,base);
        map[side]=lava;
        const auto hot=rock::neighbors(map,1,1,3,3,m);
        assert(!hot.contact && !hot.wet && hot.bank==2);
        // Only a rendered lava bed reflects fire. Never light the rock
        // against a Lumen cut, an untagged edit, a hole or a crop edge.
        for (int other : {0x4290,0x42bf,195,-1,0x5bc3}) {
            map[side]=int16_t(other);
            assert(!rock::neighbors(map,1,1,3,3,m).bank);
        }
        assert(!rock::neighbors({base},0,0,1,1,m).bank);
        map[side]=lava;
        map[8-side]=0x41ff;
        const auto wet=rock::neighbors(map,1,1,3,3,m);
        assert(wet.wet && !wet.contact);
        Quad red{},cold{},still{};
        rock::paint(red,{0,0,0},1,1,beds::unpack(base),hot,dim,0);
        rock::paint(cold,{0,0,0},1,1,beds::unpack(base),wet,dim,0);
        rock::paint(still,{0,0,120},1,1,beds::unpack(base),wet,dim,0);
        assert(red.tr>cold.tr && red.tg>cold.tg);
        assert(cold.tr==still.tr && cold.bg==still.bg && cold.tb==still.tb);
    }
    const auto exposed=rock::neighbors({-1,lava},0,1,1,2,2);
    const auto roof=rock::neighbors({crust,lava},0,1,1,2,2);
    assert(exposed.open && !roof.open);
    // Different phases and speeds above and below the meniscus must
    // still share the same opaque lower and upper edge pigments.
    for(int f=0;f<8;++f) for(int g=0;g<8;++g) for(int x=0;x<16;++x) {
        const auto a=rock::moving(2,f,14,x,15);
        const auto b=rock::moving(2,g,15,x,0);
        const auto lip=rock::moving(2,f,14,x,0);
        assert(a.rgb==b.rgb && a.alpha==255 && b.alpha==255);
        assert(((lip.rgb>>8)&255u)>((b.rgb>>8)&255u)+100);
    }
    unsigned runs=0;
    for (int y=-2;y<=2;++y) for (int x=-2;x<=2;++x) {
        const auto wx=uint32_t(x), wy=uint32_t(y);
        Quad start{},last{};
        float low=1,high=0;
        for (unsigned t=0;t<=1440;++t) {
            const rock::Clock clock{wx,wy,t%1440};
            const rock::Clock pan{wx-19,wy-11,t%1440};
            Quad q{},moved{},below{},top{},sealed{},inside{};
            rock::paint(q,clock,0,0,stone,{15},dim,0);
            rock::paint(moved,pan,19,11,stone,{15},dim,0);
            rock::paint(below,clock,0,1,stone,{15},dim,0);
            if (!t) start=q;
            else assert(std::abs(q.tr-last.tr)<.006f && std::abs(q.bb-last.bb)<.006f);
            last=q;
            assert(q.u0==start.u0 && q.v0==start.v0 && q.ta==1 && q.ba==1);
            assert(q.tr==moved.tr && q.bb==moved.bb && q.u0==moved.u0 && q.v0==moved.v0);
            assert(q.br==below.tr && q.bg==below.tg && q.bb==below.tb);
            low=std::min(low,q.tr); high=std::max(high,q.tr);
            rock::paint(top,clock,0,0,flow,exposed,dim,0);
            rock::paint(sealed,clock,0,0,flow,roof,dim,0);
            rock::paint(inside,clock,0,0,flow,{15},dim,0);
            assert(sealed.u0==inside.u0 && sealed.v0==inside.v0);
            assert(top.u0!=inside.u0 || top.v0!=inside.v0);
            for (int mask : {14,15}) {
                const int frame=(rock::motif(clock,0,0,2,mask)-rock::page[2])/rock::count(2);
                const int next=(rock::motif(clock,0,1,2,mask)-rock::page[2])/rock::count(2);
                const int drift=(next+8-frame)&7;
                assert(drift>=2 && drift<=4);
            }
            ++runs;
        }
        assert(last.tr==start.tr && last.bb==start.bb && high-low>.13f);
    }
    std::printf("KILN_PASS %u frames, 12 hot banks, sealed roofs and clock wrap\n",runs);
}

int main() {
    kiln();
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
                        m==28 ? rock::solid(m,frame,mask,x,y) :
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

    // Traverse every shared joint in a field spanning the signed origin,
    // then sample the same location at a different camera and clock.
    unsigned bedJoints=0, imprints=0;
    for (int m : {4,17,18,19,21}) {
        const bool fossil=m==17 || m==21;
        const int dx=m!=19, dy=m==19;
        std::array<unsigned,3> hits{};
        for (int y=-32;y<=32;++y) for (int x=-48;x<=48;++x) {
            const rock::Clock world{uint32_t(x),uint32_t(y),0};
            const rock::Clock pan{uint32_t(x-17),uint32_t(y-9),1439};
            const int tile=rock::motif(world,0,0,m,15);
            const int f=(tile-rock::page[m])/rock::count(m);
            assert(f>=0 && f<3);
            ++hits[f];
            if (fossil) {
                if (f==2) {
                    assert(tile!=rock::motif(world,1,0,m,15));
                    assert(tile!=rock::motif(world,0,1,m,15));
                    ++imprints;
                }
            } else {
                const int adjacent=rock::motif(world,dx,dy,m,15);
                const int g=(adjacent-rock::page[m])/rock::count(m);
                assert(rock::fold(f,15)==rock::fold(g,0));
                ++bedJoints;
            }
            const beds::Bed bed{120,unsigned(m),false};
            const float dim=beds::shade(true,0,0);
            Quad q{}, below{}, shifted{};
            q.x1=q.y1=16;
            rock::paint(q,world,0,0,bed,{15},dim,0);
            rock::paint(below,world,0,1,bed,{15},dim,0);
            rock::paint(shifted,pan,17,9,bed,{15},dim,0);
            assert(q.x0==0 && q.y0==0 && q.x1==16 && q.y1==16);
            assert(q.ta==1 && q.ba==1 && q.flags==1);
            assert(q.br==below.tr && q.bg==below.tg && q.bb==below.tb);
            assert(q.tr==shifted.tr && q.bg==shifted.bg && q.bb==shifted.bb);
            assert(q.u0==shifted.u0 && q.v0==shifted.v0);
        }
        for (auto n:hits) assert(n>300 && n<4100);
        if (fossil) continue;
        // Check the packed texels too. At minimum light and the coolest
        // tint, a shared joint must still separate from its brighter lip.
        for (int f=0;f<3;++f) for (int edge : {0,15}) {
            const int image=rock::slot(m,f,15);
            const auto green=[&](int offset) {
                const int t=rock::fold(f,edge)+offset;
                return atlas[rock::pixelIndex(image,dx ? edge:t,dy ? edge:t)+1];
            };
            const int gap=std::max(green(-1),green(1))-green(0);
            assert(gap*beds::shade(true,0,0)*.82f>=9.f);
        }
    }
    std::printf("BEDDING_PASS %u shared joints, %u spaced imprints\n",bedJoints,imprints);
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
        const auto a=rock::stainPair(uint32_t(x),uint32_t(y));
        const auto b=rock::stainPair(uint32_t(x+1),uint32_t(y));
        const auto d=rock::stainPair(uint32_t(x),uint32_t(y+1));
        assert(a.bottom==d.top && std::abs(a.top-b.top)<=.25001f);
        for (int liquid : {1,2}) {
            // A surface ripple traverses the shared port in three phases.
            const int aFrame=(rock::motif(corner,0,0,liquid,14)-rock::page[liquid])/rock::count(liquid);
            const int bFrame=(rock::motif(corner,1,0,liquid,14)-rock::page[liquid])/rock::count(liquid);
            assert(((aFrame+3)&7)==bFrame);
        }
        const auto joins=rock::fissures(uint32_t(x),uint32_t(y),15);
        assert((joins&2)==((rock::fissures(uint32_t(x+1),uint32_t(y),15)&8)>>2));
        assert((joins&4)==((rock::fissures(uint32_t(x),uint32_t(y+1),15)&1)<<2));
        for(int mask=0;mask<16;++mask)
            assert(rock::fissures(uint32_t(x),uint32_t(y),mask)==(joins&mask));
    }
    // A retained wall and a disturbed lower cell invalidate the fast
    // path even when all four Prisma variants have matching low bytes.
    std::vector<int16_t> patch(9,0x41ff);
    patch[1]=0x61fe;
    patch[3]=0x41f0;
    auto center=rock::neighbors(patch,1,1,3,3,1);
    assert(center.mask==15 && !center.contact && center.wet && !center.unsupported);
    patch[7]=0x61fd;
    center=rock::neighbors(patch,1,1,3,3,1);
    assert(center.mask==11 && !center.contact && center.unsupported);
    patch[7]=120;
    center=rock::neighbors(patch,1,1,3,3,1);
    assert(center.mask==11 && center.contact==4 && !center.unsupported);
    patch[7]=-1;
    center=rock::neighbors(patch,1,1,3,3,1);
    assert(center.mask==11 && !center.contact && center.unsupported);
    for (int f=0;f<3;f++) for (int mask=0;mask<16;++mask) {
        assert((rock::fracture(8,0,f,mask)==0)==bool(mask&1));
        assert((rock::fracture(15,8,f,mask)==0)==bool(mask&2));
        assert((rock::fracture(8,15,f,mask)==0)==bool(mask&4));
        assert((rock::fracture(0,8,f,mask)==0)==bool(mask&8));
    }
    assert(rock::natural({195,27,true})); // C4 Corrosive shares the Lava projection
    assert(!rock::natural({151,27,true})); // Lumen still wins
    assert(!rock::neighbors({0x41ff},0,0,1,1,1).contact);
    assert(!rock::neighbors({0x41ff,0x41ff},0,0,2,1,1).contact);
    assert(!rock::neighbors({0x41ff,0x41f8},0,0,1,2,1).contact);
    assert(rock::neighbors({0x41ff,0x41f8},0,0,1,2,1).unsupported);
    assert(rock::neighbors({0x4578,0x41ff,0x42cf},1,0,3,1,1).bank==2);
    assert(rock::neighbors({0x41ff,71},0,0,2,1,1).contact==2); // retaining wall
    assert(!rock::neighbors({0x41ff,-1},0,0,2,1,1).contact); // mined out
    const std::array<int,4> side{1,5,7,3};
    std::set<int> details;
    unsigned edges=0;
    for (int m : {2,4,5,7,13,14,16,24,26,27,28}) for (int dir=0;dir<4;++dir) {
        for (unsigned fill=1;fill<=15;++fill) {
            std::vector<int16_t> map(9,-1);
            map[4]=int16_t(0x4100u|(239u+fill));
            map[side[dir]]=int16_t(0x4000|(m<<8)|((m==24 || m==26) ? 255 : 199));
            const auto face=rock::neighbors(map,1,1,3,3,1,fill);
            if (!dir && fill<15) { assert(!face.contact); continue; }
            assert(face.contact==(1<<dir) && face.bank==unsigned(m));
            for (unsigned f=0;f<6;++f) {
                rock::Clock a{uint32_t(-1),uint32_t(-1),6*f};
                rock::Clock b{uint32_t(-15),uint32_t(-3),6*f};
                Quad base{},mark{},pan{};
                base.x1=base.y1=15;
                rock::paint(base,a,1,1,beds::unpack(map[4]),face,.72f,5);
                rock::glint(mark,base,a,1,1,face,fill,.72f);
                rock::glint(pan,base,b,15,3,face,fill,.72f);
                assert(mark.y0==base.y0 && mark.y1==base.y1 && mark.flags==1);
                assert(mark.u0==pan.u0 && mark.v0==pan.v0 && mark.u1==pan.u1 && mark.v1==pan.v1);
                assert((mark.u1<mark.u0)==(dir==1) && (mark.v1<mark.v0)==(dir==2));
                assert(std::abs(std::abs(mark.v1-mark.v0)*rock::height-(16*fill/15.f-.1f))<.001f);
                const int u=int((mark.u0+mark.u1)*.5f*rock::width);
                const int v=int((mark.v0+mark.v1)*.5f*rock::height);
                const int image=(v-rock::head)/16*rock::cols+u/16;
                assert(image==rock::sprites+((dir&1)?12:0)+((m==2 || m==24)?6:0)+int(f));
                assert(image<rock::sprites+rock::glints);
                details.insert(image);
                ++edges;
            }
        }
    }
    assert(details.size()==rock::glints);
    for (int i : details) {
        int visible=0;
        for (int y=0;y<16;++y) for(int x=0;x<16;++x)
            if (atlas[rock::pixelIndex(i,x,y)+3]) ++visible;
        assert(visible>32 && visible<144);
    }
    std::printf("RIPPLE_PASS %u wet edges, %d contact frames\n",edges,rock::glints);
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
