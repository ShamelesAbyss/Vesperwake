// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <cstdint>

namespace eidolith::lumen::habitat {
// Last 32 rows in the upper-right shelf. All offsets refer to the
// original artist's untrimmed cell pivot, never the visible crop edge.
constexpr unsigned left=512, top=480, cols=1280, rows=32;
struct Pose {
    uint16_t x;
    uint8_t y,w,h;
    int8_t dx,dy;
    uint16_t end;
};
struct Clip { uint8_t first,count; };
#include "habitat_cells.inc"

constexpr bool valid() noexcept {
    uint32_t last=0;
    for (const auto pixel:dots) {
        const auto index=pixel>>16;
        if (index<=last || index>=cols*rows) return false;
        last=index;
    }
    for (const auto& f:frames) {
        if (!f.x || !f.y || !f.w || !f.h || f.x+f.w>=cols || f.y+f.h>=rows) return false;
    }
    return sizeof(dots)<=64000;
}
static_assert(valid(), "Habitat shelf bounds");

template<unsigned Width, unsigned Height>
inline void upload(uint8_t* dest) noexcept {
    static_assert(Width>=left+cols && Height>=top+rows);
    for (const auto pixel:dots) {
        const unsigned i=pixel>>16;
        auto* p=dest+4u*((top+i/cols)*Width+left+i%cols);
        const unsigned r=(pixel>>11)&31u,g=(pixel>>5)&63u,b=pixel&31u;
        p[0]=uint8_t((r<<3)|(r>>2));
        p[1]=uint8_t((g<<2)|(g>>4));
        p[2]=uint8_t((b<<3)|(b>>2));
        p[3]=255;
    }
}

// Rust WLD1/WLF1 owns all decisions. Only a feeding pose gets a land
// sign. The existing seed courier has distinct species and no sprig cue.
// A submerged skate carries its school through the same legal water cells.
struct Layer {
    Clip clip;
    float x,y,pixelsPerTile;
};
constexpr Layer sign(int species, int action) noexcept {
    if (species==14 && action<=7) return {action==3 ? scatter : shoal,0,.19f,34};
    if (species==16 && action<=7) return {jellies,-.22f,.10f,36};
    // STALK is published only when the hunter has sight of a neighbour.
    // Let the local shoal scatter over a reef eel and the deep jellies
    // contract below a trench leviathan. Neither creates another target.
    if (action==5 && species==15) return {scatter,.16f,-.245f,52};
    if (action==5 && species==17) return {jellies,.21f,.16f,36};
    if (action==11) {
        switch(species) {
            case 12: case 22: case 24: case 28: return {bee,.31f,-.39f,22};
            case 18: return {needle,.28f,-.32f,24};
            case 20: case 26: return {veil,.25f,-.31f,22};
            case 30: case 38: return {ants,0,.433f,36};
            case 32: return {fungus,.20f,.357f,29};
            case 40: case 42: return {embers,0,.34f,30};
        }
    }
    return {{0,0},0,0,1};
}

// The published motion tick wraps after 240 ticks. Round to a whole
// number of loops per period, then preserve the authored frame ratios.
// The non-looping startle clip returns along its path between bursts.
inline const Pose& frame(Clip c,unsigned tick,unsigned home,bool motion) noexcept {
    const auto* f=frames+c.first;
    if (!motion) return *f;
    const uint32_t duration=f[c.count-1].end;
    const bool startle=c.first==scatter.first;
    const uint32_t period=startle ? duration*2u : duration;
    const uint32_t loops=(4000u+period/2u)/period;
    uint32_t ms=(((tick*loops+home*37u)%240u)*period)/240u;
    if (ms>=duration) ms=period-ms-1u;
    for (unsigned i=0;i+1u<c.count;++i) if (ms<f[i].end) return f[i];
    return f[c.count-1];
}

// At most one extra textured quad. No actor, animation cache, heap
// allocation or new material binding. Input is already range-checked.
template<unsigned Width,unsigned Height,class Q>
inline bool draw(const Q& q,Q& out) noexcept {
    const auto layer=sign(int(q.u0),int(q.u1));
    if (!layer.clip.count) return false;
    const auto& f=frame(layer.clip,unsigned(q.y1),unsigned(q.tb),q.tr!=0);
    const bool west=q.v0<0.f;
    const float scale=q.x1/layer.pixelsPerTile;
    const float anchor=layer.x*q.x1+f.dx*scale;
    const float x=q.x0+(west ? -anchor-f.w*scale : anchor);
    const float y=q.y0+q.x1*layer.y+f.dy*scale;
    const float l=(left+f.x)/float(Width), r=(left+f.x+f.w)/float(Width);
    out={x,y,x+scale*f.w,y+scale*f.h,west?r:l,(top+f.y)/float(Height),
         west?l:r,(top+f.y+f.h)/float(Height),1,1,1,1,1,1,1,1,4u};
    return true;
}
} // namespace eidolith::lumen::habitat
