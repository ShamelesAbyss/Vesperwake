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

// Only a REST or SHELTER arrival advertises a perch. An air goal can be
// reached several tiles above a ledge, and a shelter may still be across it.
constexpr unsigned travelRole(unsigned id, unsigned intent, bool arrived) noexcept {
    if (intent==7 && !arrived) return 1;
    if (intent==5 && !arrived && (id==21 || id==25)) return 3; // jackal / lynx stalk
    const auto role=choice(int(intent),!arrived && intent!=0);
    if (!role && ((id>=7 && id<=13) || id==20 || id==28)) return 1;
    if (role==3 && (id==21 || id==25 || id==27)) return 0; // no walking in cover
    return role;
}

// Continuous clips built from a single bank or skim. Use whole cycles per
// WLD1 period so a tick wrap cannot skip a pose. The manta lifts back out
// of its shallow skim, the swift's bank already closes on a level glide.
constexpr uint32_t cycle(const Track& t,unsigned tick,unsigned home,
                         unsigned loops,bool reverse=false) noexcept {
    const auto period=duration(t)*(reverse?2u:1u);
    const auto ms=((tick*loops+home*37u)%240u)*period/240u;
    return ms<duration(t) ? ms : period-ms-1u;
}

// Bounded render-worker continuity. A home mark follows a body when the HUD
// exchanges focus. This cache has no actor position, target, AI or save state.
class Playback {
    struct Cursor {
        uint32_t key=0, stamp=0, tick=0, elapsed=0, track=0;
        uint8_t step=16, quiet=0;
    };
    Cursor slots[32]{};
    uint32_t serial=0;
    Cursor* cursor(unsigned key) noexcept {
        Cursor* c=&slots[0];
        for (auto& slot: slots) {
            if (slot.key==key) { c=&slot; break; }
            if (serial-slot.stamp > serial-c->stamp) c=&slot;
        }
        return c;
    }
    // Rust can pause a grazer mid-route without clearing its goal.
    // Wait for two unchanged wildlife beats, ignoring repeated displays.
    static bool settled(Cursor& c,unsigned step,unsigned delta,bool reset) noexcept {
        c.quiet=uint8_t(reset ? 6u : c.step!=step ? 0u : std::min(6u,c.quiet+delta));
        c.step=uint8_t(step);
        return c.quiet>=6;
    }
    template<class Q> static unsigned worldStep(const Q& q) noexcept {
        return (q.v0<0 ? 16u-unsigned(q.tg) : unsigned(q.tg))&15u;
    }

    // The goat carries its weight through six poses and the deer through
    // four. Lead and trail at the sole, in 1/64 tiles. Ease off before
    // each transfer so the authored recovery doesn't double the reach.
    // The signed distance runs forward in both facings, never on a timer.
    template<class Q> static unsigned carry(const Q& q,const Frame& f,float scale,Q* dst) noexcept {
        constexpr unsigned rows=6;
        constexpr int8_t goat[16]={2,-2,-3, 5,4,3, -1,-5, 0,-1,-2, -2,-3,-4, 4,3};
        constexpr int8_t deer[16]={5,3,2,1,0, 3,2,1, 0,-1,-2,-4,-5, 2,-1,-3};
        if(f.oy<=int(rows) || f.oy>f.h)return 1;
        const float drift=(q.u0==24 ? goat : deer)[unsigned(q.tg)]*(q.v0*q.x1/64.f);
        const Q whole=dst[0];
        // Reuse every texel, including the banner tail. Contiguous strip
        // edges share the same screen and atlas coordinate. The torso
        // keeps its original pivot, as do all non-walking poses.
        for (unsigned i=0;i<=rows;++i) {
            auto& part=dst[i];
            part=whole;
            if(i) {
                const float offset=drift*(float(i)/rows);
                part.x0+=offset; part.x1+=offset;
                part.y0=dst[i-1].y1;
                part.v0=dst[i-1].v1;
            }
            if(i<rows) {
                const unsigned line=f.oy-rows+i;
                part.y1=whole.y0+line*scale;
                part.v1=(f.y+line)/float(height);
            }
        }
        return rows+1;
    }
    uint32_t advance(unsigned key, unsigned track, unsigned tick, bool animate,
                     unsigned step=16, bool* planted=nullptr) noexcept {
        Cursor* c=cursor(key);
        const Track& t=tracks[track];
        const uint32_t span=duration(t)*60u;
        const auto delta=(240+tick-c->tick)%240;
        const bool fresh=c->key!=key || c->track!=track || serial-c->stamp>3;
        const bool still=settled(*c,step,delta,fresh || !animate || step>=16 || c->step>=16);
        if (planted) *planted=still;
        if (fresh) {
            // Desynchronize established loops. Always start a one-shot on pose 0.
            c->elapsed=animate && t.loop ? ((key*15731u)%span) : 0u;
        } else if (animate) {
            c->elapsed+=delta*1000u;
            c->elapsed=t.loop ? c->elapsed%span : std::min(c->elapsed,span);
        }
        c->key=key; c->track=track; c->tick=tick; c->stamp=serial;
        return c->elapsed/60u;
    }
public:
    void begin() noexcept { ++serial; }

    // A fawn and an adult can share a home. Use a separate key in the same
    // bounded cache. Undo facing for the stillness test only: turning on
    // the spot changes the signed gait phase but not the world subcell.
    template<class Q> bool hoovesPlanted(const Q& q) noexcept {
        const unsigned key=0x800000u|(unsigned(q.tb)<<6u)|unsigned(q.u0);
        auto& c=*cursor(key);
        const unsigned tick=unsigned(q.y1);
        const unsigned step=worldStep(q);
        if (c.key!=key || serial-c.stamp>3) c.step=16;
        const bool planted=settled(c,step,(240u+tick-c.tick)%240u,q.v1!=0);
        c.key=key; c.tick=tick; c.stamp=serial;
        return planted;
    }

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

    // Returns true only during an animated ground stride, for contact flecks.
    template<class Q> bool body(const Q& q,Q* dst,unsigned& count) noexcept {
        Q& out=dst[0];
        const unsigned id=unsigned(q.u0);
        const unsigned intent=unsigned(q.u1), tick=unsigned(q.y1);
        const bool arrived=q.v1!=0.f, animate=q.tr!=0.f;
        const bool ground=id>=18 && id!=20 && id!=28 && id!=34 && id!=36;
        const bool walking=ground && !arrived && (intent==1 || intent==2 ||
            intent==5 || intent==6 || intent==7);
        const auto& roles=bodies[id-4];
        unsigned role=travelRole(id,intent,arrived);
        // A dune hare's travel slot is an inspection of the salt crust.
        // Bound to the destination, then investigate the ground on arrival.
        if (id==22 && walking) role=2;
        if (id==22 && arrived && (intent==1 || intent==2)) role=1;
        unsigned track=roles[role];
        const unsigned key=(unsigned(q.tb)<<6u)|id;
        bool planted=false;
        // A grazer may turn without advancing. Keep signed distance for
        // the pose and use the world subcell for the quiet interval.
        const bool hoofed=id==24 || id==26;
        const unsigned step=hoofed ? worldStep(q) : unsigned(q.tg);
        auto ms=advance(key,track,tick,animate,walking ? step : 16u,&planted);
        if (animate) {
            if (walking) {
                if (planted) {
                    track=roles[0];
                    ms=0;
                } else {
                    ms=duration(tracks[track])*unsigned(q.tg)/16u;
                }
            } else if (role==1 && (id==6 || id==8)) {
                ms=cycle(tracks[track],tick,key,id==6 ? 2u : 7u,id==6);
            } else if (role==0 && (id==16 || id==34) && ms>=duration(tracks[track])) {
                // Let an echo call / sonar ping finish before the whale
                // breathes at rest or the prism bat resumes its glide.
                track=roles[id==16 ? 3 : 1];
                ms=cycle(tracks[track],tick,key,id==16 ? 1u : 5u);
            }
        }
        const auto& t=tracks[track];
        const bool west=q.v0<0.f, flip=west && !t.west;
        const auto& f=pose(t,west,ms);
        // Cell units in tiles. Preserve each original pose's anchor, including
        // off-centre tails, changing lift, and mirrored one-facing sheets.
        constexpr float sizes[40]={
            2.45f,2.60f,2.55f,2.10f,1.70f,2.80f,1.65f,2.80f,1.65f,2.10f,
            2.10f,2.20f,3.00f,2.95f,1.45f,2.10f,1.60f,2.05f,1.95f,2.20f,
            2.25f,2.15f,2.40f,2.10f,1.95f,2.25f,1.50f,1.60f,1.40f,1.90f,
            1.85f,2.00f,1.95f,2.10f,1.55f,2.25f,1.45f,2.15f,1.90f,2.30f};
        // Flocking birds REST only over a confirmed solid tile. Their
        // tucked roost cells use a foot pivot instead of a wing centre.
        const bool perch=intent==4 && arrived && (id==8 || id==10);
        const float scale=q.x1*sizes[id-4]/42.f;
        const float left=q.x0-scale*(flip ? f.w-f.ox : f.ox);
        const float top=q.y0+(ground || perch ? .5f*q.x1 : 0.f)-scale*f.oy;
        const float s=f.x/float(width), u=(f.x+f.w)/float(width);
        out={left,top,left+f.w*scale,top+f.h*scale,
             flip?u:s,f.y/float(height),flip?s:u,(f.y+f.h)/float(height),
             1.f,1.f,1.f,1.f,1.f,1.f,1.f,1.f,4u};
        const bool stride=animate && walking && !planted;
        count=stride && hoofed ? carry(q,f,scale,dst) : 1u;
        return stride;
    }
};
} // namespace eidolith::lumen::foundry
