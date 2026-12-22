// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <algorithm>
#include <cmath>
#include <cstdint>

// Command 8 revision 3: presentation only. Rust supplies the position, intent,
// direction and a modulo-240 animation tick on the same immutable snapshot.
namespace eidolith::lumen::foundry {
struct Frame { uint16_t x, y; uint8_t w, h; int16_t ox, oy; uint16_t end; };
struct Track { uint16_t start; uint8_t count, west, loop; };
#include "foundry_cells.inc"
static_assert(width <= 2048 && height <= 2048);

// The original 512-square scene occupies the top-left of the combined texture.
// Apply this only to incoming scene quads, never to actors or UI/terrain glyphs.
template<class Q> Q scene(Q q) noexcept {
    if (q.flags == 4u) {
        q.u0 *= 512.f/width; q.u1 *= 512.f/width;
        q.v0 *= 512.f/height; q.v1 *= 512.f/height;
    }
    return q;
}
constexpr unsigned choice(int action, bool moving) noexcept {
    switch (action) {
        case 3: return 2; // startled / fleeing
        case 4: case 7: return 3; // resting or seeking cover
        case 8: return 4; // telegraph
        case 9: return 5; // strike
        case 10: case 12: return 6; // retreat or repelled
        case 11: return 7; // feed
        default: return moving ? 1 : 0;
    }
}
constexpr uint32_t duration(const Track& t) noexcept {
    return cells[t.start+t.count-1].end;
}
constexpr const Frame& pose(const Track& t, bool west, uint32_t ms) noexcept {
    const unsigned start=t.start+(t.west && west ? t.count : 0);
    if (t.loop) ms %= duration(t);
    for (unsigned i=0; i<t.count-1u; ++i)
        if (ms < cells[start+i].end) return cells[start+i];
    return cells[start+t.count-1];
}

// Bounded render-worker continuity. A home mark follows a body when the HUD
// exchanges focus. This cache has no actor position, target, AI or save state.
class Playback {
    struct Cursor {
        uint32_t key=0, stamp=0, tick=0, elapsed=0, track=0;
    };
    Cursor slots[32]{};
    uint32_t serial=0;
    uint32_t advance(unsigned key, unsigned track, unsigned tick, bool animate) noexcept {
        Cursor* c=&slots[0];
        for (auto& slot: slots) {
            if (slot.key==key) { c=&slot; break; }
            if (serial-slot.stamp > serial-c->stamp) c=&slot;
        }
        const Track& t=tracks[track];
        const uint32_t span=duration(t)*60u;
        if (c->key!=key || c->track!=track || serial-c->stamp>3) {
            // Desynchronize established loops. Always start a one-shot on pose 0.
            c->elapsed=animate && t.loop ? ((key*15731u)%span) : 0u;
        } else if (animate) {
            c->elapsed+=((240+tick-c->tick)%240)*1000u;
            c->elapsed=t.loop ? c->elapsed%span : std::min(c->elapsed,span);
        }
        c->key=key; c->track=track; c->tick=tick; c->stamp=serial;
        return c->elapsed/60u;
    }
public:
    void begin() noexcept { ++serial; }

    // Command 15. The counter supplies the foot position, tile pitch,
    // animation tick, role, facing, offer state and motion permission.
    template<class Q> bool keeper(Q& q) noexcept {
        if (!(std::isfinite(q.x0) && std::isfinite(q.y0) && q.x1>0.f && q.x1<=1024.f &&
              q.y1>=0.f && q.y1<240.f && q.y1==std::floor(q.y1) &&
              (q.u0==0.f || q.u0==1.f) && (q.v0==-1.f || q.v0==1.f) &&
              q.u1>=0.f && q.u1<=2.f && q.u1==std::floor(q.u1) &&
              (q.v1==0.f || q.v1==1.f))) return false;
        const unsigned role=unsigned(q.u0);
        const unsigned track=market[role][unsigned(q.u1)];
        const auto& f=pose(tracks[track],q.v0<0.f,
            advance(0x500000u+role,track,unsigned(q.y1),q.v1!=0.f));
        // Equal standing heights for the two different source cell sizes.
        const float scale=q.x1/13.5f;
        const float left=q.x0-f.ox*scale, top=q.y0-f.oy*scale;
        q={left,top,left+f.w*scale,top+f.h*scale,
           f.x/float(width),f.y/float(height),(f.x+f.w)/float(width),(f.y+f.h)/float(height),
           1,1,1,1,1,1,1,1,4u};
        return true;
    }

    // Command 14 uses the original portrait rectangle, UV and top tint as
    // a fallback. The four copied bottom floats carry the WLD1 fields.
    template<class Q> bool duel(Q& q) noexcept {
        if (!(q.br>=1 && q.br<=10 && q.br==std::floor(q.br) &&
              q.bg>=1 && q.bg<=5 && q.bg==std::floor(q.bg) &&
              q.bb>=-2000000 && q.bb<=2000000 &&
              q.ba>=-240 && q.ba<=240 && q.ba==std::floor(q.ba) &&
              q.x1>q.x0 && q.y1>q.y0)) return false;
        const unsigned id=unsigned(q.br), state=unsigned(q.bg);
        const unsigned act=state==5 ? 5 : state==4 ? 4 : state==3 ? 3 :
            std::abs(q.bb)<=36.f ? 2 : q.bb<0.f ? 1 : 0;
        const unsigned track=bosses[id-1][act];
        const auto& t=tracks[track];
        const unsigned tick=q.ba==0 ? 0 : unsigned(std::abs(q.ba))-1;
        const bool west=q.ba<0;
        const auto& f=pose(t,west,advance(0x400000u+id,track,tick,q.ba!=0));
        const float size=q.x1-q.x0;
        const float scale=size*(id==1 || id==5 ? 1.34f : 1.20f)/68.f;
        const float left=q.x0+.5f*size-scale*f.ox;
        const float top=q.y0+((id==1 || id==5) ? .96f : .5f)*size-scale*f.oy;
        q={left,top,left+f.w*scale,top+f.h*scale,
           f.x/float(width),f.y/float(height),(f.x+f.w)/float(width),(f.y+f.h)/float(height),
           q.tr,q.tg,q.tb,q.ta,q.tr,q.tg,q.tb,q.ta,4u};
        return true;
    }

    template<class Q> void body(const Q& q, Q& out) noexcept {
        const unsigned id=unsigned(q.u0);
        const unsigned action=choice(int(q.u1),q.v1==0.f && q.u1!=0.f);
        const unsigned track=bodies[id-4][action];
        const unsigned key=(unsigned(q.tb)<<6u)|id;
        const auto& t=tracks[track];
        const bool west=q.v0<0.f, flip=west && !t.west;
        const auto& f=pose(t,west,advance(key,track,unsigned(q.y1),q.tr!=0.f));
        // Cell units in tiles. Preserve each original pose's anchor, including
        // off-centre tails, changing lift, and mirrored one-facing sheets.
        constexpr float sizes[40]={
            2.45f,2.60f,2.55f,2.10f,1.70f,2.80f,1.65f,2.80f,1.65f,2.10f,
            2.10f,2.20f,3.00f,2.95f,1.45f,2.10f,1.60f,2.05f,1.95f,2.20f,
            2.25f,2.15f,2.40f,2.10f,1.95f,2.25f,1.50f,1.60f,1.40f,1.90f,
            1.85f,2.00f,1.95f,2.10f,1.55f,2.25f,1.45f,2.15f,1.90f,2.30f};
        const bool ground=id>=18 && id!=20 && id!=28 && id!=34 && id!=36;
        const float scale=q.x1*sizes[id-4]/42.f;
        const float left=q.x0-scale*(flip ? f.w-f.ox : f.ox);
        const float top=q.y0+(ground ? .5f*q.x1 : 0.f)-scale*f.oy;
        const float s=f.x/float(width), u=(f.x+f.w)/float(width);
        out={left,top,left+f.w*scale,top+f.h*scale,
             flip?u:s,f.y/float(height),flip?s:u,(f.y+f.h)/float(height),
             1.f,1.f,1.f,1.f,1.f,1.f,1.f,1.f,4u};
    }
};
} // namespace eidolith::lumen::foundry
