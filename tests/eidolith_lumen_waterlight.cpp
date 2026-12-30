// SPDX-License-Identifier: Apache-2.0
#include "eidolith_waterlight.hpp"

#include <array>
#include <cassert>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <limits>
#include <set>
#include <utility>

namespace rock=eidolith::lumen::strata;
namespace beds=eidolith::lumen::beds;
namespace water=eidolith::lumen::waterlight;
struct Quad {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
static_assert(sizeof(Quad)==68);
static bool same(const Quad& a,const Quad& b) {
    return std::memcmp(&a,&b,sizeof(Quad))==0;
}
static int source(const Quad& q) {
    assert(q.flags==1 && q.u0>0 && q.u1<1 && q.v1<1 && q.v1>q.v0);
    assert(int(q.v0*rock::height)==rock::cutsEnd);
    const int x=int(q.u0*rock::width);
    assert(x%16==0 && int(q.u1*rock::width)==x+15);
    return x/16;
}
static Quad waterQuad(const rock::Clock& clock,int col,int row,beds::Bed bed,rock::Face face) {
    Quad q{};
    q.x0=7; q.x1=39; q.y0=3; q.y1=35;
    rock::paint(q,clock,col,row,bed,face,.86f,0);
    return q;
}

static void pool() {
    constexpr int16_t wet=0x41ff;
    const auto bed=beds::unpack(wet);
    const std::vector<int16_t> grid={-1,-1,-1,wet,wet,wet,wet,wet,wet};
    const auto top=rock::neighbors(grid,1,1,3,3,1);
    assert(top.open && !top.contact && !top.unsupported);
    const water::Sky sky(.7f);
    std::set<int> slots;
    for(int x=-4;x<=4;++x) for(unsigned fill=1;fill<=15;++fill) {
        const auto sample=beds::unpack(0x4100+239+int(fill));
        for(unsigned t=0;t<1440;t+=10) {
            const rock::Clock a{uint32_t(x),uint32_t(-7),t};
            const rock::Clock pan{a.left-19u,a.top-4u,t};
            auto q=waterQuad(a,0,0,sample,top);
            auto p=waterQuad(pan,19,4,sample,top);
            const Quad original=q;
            Quad glass{},moved{};
            assert(water::illuminate(q,&glass,sky,a,0,0,sample,top,false,0,0));
            assert(water::illuminate(p,&moved,sky,pan,19,4,sample,top,false,0,0));
            assert(same(q,p) && same(glass,moved));
            assert(q.y0==original.y0 && q.y1==original.y1 && q.ta==original.ta && q.ba==original.ba);
            assert(glass.y0==q.y0 && glass.y1<=q.y1 && glass.x0==q.x0 && glass.x1==q.x1);
            assert(std::abs(glass.y1-glass.y0-std::min(24.f,32.f*fill/15))<.001f);
            assert(std::abs((glass.v1-glass.v0)*rock::height-std::min(12.f,16.f*fill/15)+.1f)<.001f);
            slots.insert(source(glass));
        }
    }
    assert(slots.size()==24 && *slots.begin()==0 && *slots.rbegin()==23);
    // A newly placed floor retains its own wet edge. Digging out the
    // floor turns a puddle into a falling streak without a mirror crest.
    const rock::Clock clock{0,0,0};
    auto sampleGrid=grid;
    for (int change : {7,1}) for(int replacement : {120,0x44c1,0x42ff}) {
        sampleGrid=grid;
        sampleGrid[change]=int16_t(replacement);
        const auto face=rock::neighbors(sampleGrid,1,1,3,3,1);
        auto q=waterQuad(clock,1,1,bed,face);
        Quad spare{};
        assert(!water::illuminate(q,&spare,sky,clock,1,1,bed,face,false,15,3));
        assert(same(spare,{}));
    }
    const auto cropped=rock::neighbors({wet},0,0,1,1,1);
    for (auto face : {cropped,rock::neighbors({-1,wet,-1},0,1,1,3,1)}) {
        auto q=waterQuad(clock,0,0,bed,face);
        Quad spare{};
        assert(!water::illuminate(q,&spare,sky,clock,0,0,bed,face,false,0,0));
    }
    auto q=waterQuad(clock,0,0,bed,top);
    const auto original=q;
    Quad spare{},lamp{},spring{};
    assert(!water::illuminate(q,&spare,sky,{},0,0,bed,top,false,12,3));
    assert(!water::illuminate(q,&spare,sky,clock,0,0,bed,top,true,0,7));
    assert(same(q,original) && same(spare,{}));
    assert(!water::illuminate<Quad>(q,nullptr,sky,clock,0,0,bed,top,false,15,3));
    q=original;
    assert(water::illuminate(q,&lamp,sky,clock,0,0,bed,top,true,12,3));
    assert(lamp.tr>lamp.tb && q.bb<original.bb);
    q=original;
    assert(water::illuminate(q,&spring,sky,clock,0,0,bed,top,true,12,7));
    assert(spring.tb>spring.tr && q.br<original.br);
    std::puts("WATERLIGHT_PASS 19440 pans and fills, 24 cuts, banks, darkness, lamp and spring");
}

static void weather() {
    Quad clear{},storm{};
    clear.x1=storm.x1=720;
    clear.y1=storm.y1=470;
    clear.ta=clear.ba=1;
    clear.br=1; clear.bg=.74f; clear.bb=.35f;
    storm.br=.33f; storm.bg=.55f; storm.bb=.92f;
    std::array<Quad,101> path{};
    for(int i=0;i<=200;++i) {
        const int step=i<=100?i:200-i;
        water::Sky sky(.85f);
        sky.wash(clear,720);
        storm.ta=storm.ba=step*.01f;
        sky.wash(storm,720);
        const auto old=sky.color;
        sky.wash(clear,719);
        auto bad=clear;
        bad.br=std::numeric_limits<float>::quiet_NaN();
        sky.wash(bad,720);
        assert(sky.color.r==old.r);
        const auto steam=beds::unpack(0x58ff);
        const rock::Clock clock{2,4,0};
        Quad spare{};
        auto q=waterQuad(clock,0,0,steam,{});
        const auto start=q;
        assert(!water::illuminate(q,&spare,sky,clock,0,0,steam,{},false,8,0));
        assert(same(spare,{}) && q.ta==start.ta && q.ba==start.ba);
        if(i<=100) {
            if(step)assert(q.tr<path[step-1].tr && q.bb>path[step-1].bb);
            path[step]=q;
        } else assert(same(path[step],q));
    }
    water::Sky day(.65f);
    day.wash(clear,720);
    const auto bed=beds::unpack(0x41ff);
    const rock::Clock clock{0,0,50};
    const rock::Face face{14,true,true};
    auto west=waterQuad(clock,0,0,bed,face),east=west;
    east.x0=445; east.x1=477;
    Quad soft{},bright{};
    assert(water::illuminate(west,&soft,day,clock,0,0,bed,face,false,0,0));
    assert(water::illuminate(east,&bright,day,clock,0,0,bed,face,false,0,0));
    assert(soft.ta<bright.ta && soft.u0==bright.u0 && soft.v0==bright.v0);
    assert(water::illuminate(west,&soft,day,clock,0,0,bed,face,true,5,3));
    assert(water::illuminate(east,&bright,day,clock,0,0,bed,face,true,5,3));
    assert(soft.ta==bright.ta && soft.tr==bright.tr && soft.tb==bright.tb);
    std::puts("WASH_PASS 201 reversible weather samples, surface and underground bearings");
}

static void flowers() {
    std::set<int> slots;
    constexpr int heights[]={156,208,260,312,364,416,468,520,572};
    std::set<std::pair<int,int>> sheets;
    for (int height : heights) for (int width : {396,468,900,972,1116,1332,1476,1620,1956})
    for (int row=0;row<2;++row) for(int frame=0;frame<4;++frame) {
        Quad blossom{};
        blossom.flags=2;
        blossom.ta=blossom.ba=1;
        blossom.x0=12; blossom.y0=13; blossom.x1=36; blossom.y1=35;
        const int x=217+frame*27, y=106+row*26;
        blossom.u0=x*(1.f/width); blossom.u1=(x+24)*(1.f/width);
        blossom.v0=y*(1.f/height); blossom.v1=(y+22)*(1.f/height);
        Quad first{},last{};
        if (height!=156 && width!=1956) {
            assert(!water::backlight(first,blossom,{0,0,0},width,height));
            continue;
        }
        sheets.emplace(width,height);
        assert(!water::backlight(first,blossom,{},width,height));
        assert(!water::backlight(first,blossom,{0,0,0},324,height));
        assert(!water::backlight(first,blossom,{0,0,0},width+1,height));
        assert(!water::backlight(first,blossom,{0,0,0},width,height+1));
        for (int other : heights) if(other!=height)
            assert(!water::backlight(first,blossom,{0,0,0},width,other));
        for(int k=0;k<4;++k) {
            auto other=blossom;
            if(k==0)other.u1+=1.f/width;
            if(k==1)other.v0-=1.f/height;
            if(k==2)other.flags=258;
            if(k==3)other.ta=0;
            assert(!water::backlight(first,other,{0,0,0},width,height));
        }
        assert(same(first,{}));
        for(unsigned t=0;t<=1440;++t) {
            Quad q{};
            assert(water::backlight(q,blossom,{0,0,t%1440},width,height));
            if (height>=468) {
                // Every appended row changes only the input normalization.
                Quad old=blossom,prior{};
                old.v0=y*(1.f/416); old.v1=(y+22)*(1.f/416);
                assert(water::backlight(prior,old,{0,0,t%1440},width,416));
                assert(same(prior,q));
            }
            const int slot=source(q);
            assert(slot==24+row*2+frame/2);
            slots.insert(slot);
            assert(q.x0==blossom.x0 && q.x1==blossom.x1 && q.y0==blossom.y0 && q.y1==blossom.y1);
            assert(q.ta<=1 && q.ba>0 && q.ba<q.ta);
            if(t==0) first=q;
            else assert(std::abs(q.ta-last.ta)<.006f);
            last=q;
        }
        assert(same(first,last));
    }
    assert(slots.size()==4 && sheets.size()==17);
    // Normalize the cut to each rejected sheet. A wrong denominator alone
    // must not be the reason an unsupported dimension fails.
    for (int width : {324,1955,1956,1957})
    for (int height : {311,313,363,364,365,415,416,417,467,468,469,519,520,521,571,572,573,624}) {
        if (width==1956 && (height==364 || height==416 || height==468 || height==520 || height==572)) continue;
        Quad sprite{},mark{};
        sprite.flags=2;
        sprite.ta=sprite.ba=1;
        sprite.x1=24; sprite.y1=22;
        sprite.u0=217.f/width; sprite.u1=241.f/width;
        sprite.v0=106.f/height; sprite.v1=128.f/height;
        assert(!water::backlight(mark,sprite,{0,0,0},width,height));
        assert(same(mark,{}));
    }
    // Both facings of Hero and tool art must leave the reflection slot
    // untouched even when the critical bit is absent.
    const auto reject=[](int height,int x,int y,int w) {
        for (bool left : {false,true}) for (unsigned flags : {2u,258u}) {
            Quad sprite{},mark{};
            sprite.flags=flags;
            sprite.ta=sprite.ba=1;
            sprite.x1=float(w); sprite.y1=48;
            sprite.u0=(left ? x+w : x)*(1.f/1956);
            sprite.u1=(left ? x : x+w)*(1.f/1956);
            sprite.v0=y*(1.f/height); sprite.v1=(y+48)*(1.f/height);
            assert(!water::backlight(mark,sprite,{0,0,0},1956,height));
            assert(same(mark,{}));
        }
    };
    for (int height : {416,468,520,572}) for (int i=0;i<54;++i)
        reject(height,2+i*36,366,32); // Swimming through Kestrel
    for (int height : {468,520,572}) {
        for (int i=0;i<6;++i) reject(height,2+i*36,418,32);
        for (int i=0;i<12;++i) reject(height,222+i*52,418,48);
    }
    for (int height : {520,572}) for (int i=0;i<13;++i)
        reject(height,2+i*36,470,32); // Sailstep and Rainruff
    for (int i=0;i<54;++i) reject(572,2+i*36,522,32);
    // A flower-sized cut in the new rows must not inherit the old light.
    for (int height : {520,572}) {
        Quad mark{},sprite{};
        sprite.flags=2;
        sprite.ta=sprite.ba=1;
        sprite.x1=24; sprite.y1=22;
        sprite.u0=217.f/1956; sprite.u1=241.f/1956;
        sprite.v0=float(height-50)/height; sprite.v1=float(height-28)/height;
        assert(!water::backlight(mark,sprite,{0,0,0},1956,height));
        assert(same(mark,{}));
    }
    std::puts("NIMBUS_PASS 8 CRB1 regions on 17 sheets, 4 accents, 1440-tick wraps and alternate sheets");
}
int main() {
    pool();
    weather();
    flowers();
}
