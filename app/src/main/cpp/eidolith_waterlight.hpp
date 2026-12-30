// SPDX-License-Identifier: Apache-2.0
#pragma once

#include "eidolith_strata.hpp"

namespace eidolith::lumen::waterlight {

struct Light { float r,g,b; };

inline Light mix(Light a,Light b,float t) noexcept {
    return {a.r+(b.r-a.r)*t,a.g+(b.g-a.g)*t,a.b+(b.b-a.b)*t};
}

// Follow the actual painter-ordered, full-width sky washes from
// ClassicVista and WaterRoad, including SkyTransit's two opacity ramps.
// The raw biome at the player's foot can change before either layer.
struct Sky {
    Light color;
    float span=0;
    explicit Sky(float day) noexcept :
        color(mix({.53f,.60f,.88f},{.94f,.88f,.72f},day)) {}

    template<class Q> void wash(const Q& q,float width) noexcept {
        if (q.flags || q.x0!=0 || q.y0!=0 || q.x1!=width ||
            !(q.y1>0 && q.ta==q.ba && q.ba>0 && q.ba<=1 &&
              q.br>=0 && q.br<=1 && q.bg>=0 && q.bg<=1 && q.bb>=0 && q.bb<=1)) return;
        span=width;
        color=mix(color,{q.br,q.bg,q.bb},q.ba);
    }
};

// LightField supplies both the visibility and the kind of nearby emitter.
// Never infer a lamp from an ore or from a neighboring concealed cell.
inline Light reflected(const Sky& sky,bool deep,unsigned level,unsigned bounce) noexcept {
    const auto ambient=deep ? Light{.22f,.33f,.55f} :
        mix(sky.color,{.86f,.96f,1.f},.28f);
    if (!level || !bounce) return ambient;
    const bool cool=bounce>=4;
    const float t=cool ? float(bounce-3)*.25f : float(bounce)/3.f;
    return mix(ambient,cool ? Light{.44f,.97f,1.f} : Light{1.f,.66f,.27f},t);
}

template<class Q>
inline void cut(Q& q,int x,float height) noexcept {
    q.flags=1;
    q.u0=(float(x)+.05f)/strata::width;
    q.u1=(float(x+strata::size)-.05f)/strata::width;
    q.v0=(float(strata::cutsEnd)+.05f)/strata::height;
    q.v1=(float(strata::cutsEnd)+height-.05f)/strata::height;
}

// Return true for a second terrain slot. A shore contact owns that slot,
// even where a one-cell puddle touches the floor. Cool submerged spring
// light and amber lamplight reach the body without adding more geometry.
template<class Q>
bool illuminate(Q& base,Q* second,const Sky& sky,const strata::Clock& clock,
                int c,int r,beds::Bed bed,strata::Face face,bool deep,
                unsigned level,unsigned bounce) noexcept {
    if (!clock.anchored || (deep && !level)) return false;
    const bool pool=bed.material==1;
    const bool surface=pool && face.open && !face.unsupported;
    const bool mist=bed.material==24 || bed.material==25;
    if (!surface && !mist && !(pool && level && bounce)) return false;
    const auto light=reflected(sky,deep,level,bounce);
    // Taper the surface pigment out at its lower edge. Mist borrows the
    // sky at both ends, preserving the original alpha and weather motion.
    const float strength=mist ? .46f : (bounce && level ? .43f : .24f);
    const auto tint=[&](float& red,float& green,float& blue) {
        red*=1.f-strength*(1.f-light.r);
        green*=1.f-strength*(1.f-light.g);
        blue*=1.f-strength*(1.f-light.b);
    };
    tint(base.tr,base.tg,base.tb);
    if (mist || (level && bounce)) tint(base.br,base.bg,base.bb);
    if (!surface || !second || face.contact || base.x1-base.x0<6.f ||
        base.y1-base.y0<2.f) return false;
    const auto wx=clock.left+uint32_t(c), wy=clock.top+uint32_t(r);
    const int phase=int((clock.tick/10u+(wy&15u))%6u);
    const int facet=int((wx+wy*3u)&3u);
    const float fill=bed.fill ? bed.fill/15.f : 1.f;
    const float rows=std::min(float(strata::strip),fill*strata::size);
    auto& q=*second;
    q=base;
    cut(q,phase*64+facet*strata::size,rows);
    q.y1=std::min(base.y1,base.y0+(base.y1-base.y0)*(rows/(fill*strata::size)));
    // The broad reflection follows the same celestial bearing as
    // Vitrial and WaterRoad. Only its flecks are anchored to the waves.
    // Underground emitters always retain their own pigment.
    float glare=0;
    if (!deep && sky.span>0 && !(level && bounce)) {
        const float distance=std::abs((q.x0+q.x1)*.5f-sky.span*.64f);
        const float radius=std::max(3.5f*(q.x1-q.x0),sky.span*.14f);
        const float k=std::max(0.f,1.f-distance/radius);
        glare=k*k*(3.f-2.f*k);
    }
    const auto sheen=mix(light,{1.f,.97f,.88f},glare*.66f);
    q.tr=sheen.r; q.tg=sheen.g; q.tb=sheen.b;
    q.br=light.r*.77f; q.bg=light.g*.89f; q.bb=light.b;
    q.ta=deep || (level && bounce) ? 1.f : .46f+.54f*glare;
    q.ba=q.ta;
    return true;
}

// Match only the eight BlightSheet regions already admitted by CRB1's
// occupied, visible, exposed, on-screen and line-of-sight checks. Ignore
// every other Surveyor cut including the hero, portraits and placeholders.
inline constexpr unsigned maxFlowers=8;
template<class Q>
bool backlight(Q& mark,const Q& sprite,const strata::Clock& clock,int width,int height) noexcept {
    const bool original=height==156 && (width==396 || width==468 || width==900 || width==972 ||
                            width==1116 || width==1332 || width==1476 || width==1620 || width==1956);
    const bool extended=width==1956 && (height==208 || height==260 || height==312 ||
                                       height==364 || height==416 || height==468 ||
                                       height==520 || height==572);
    if (!clock.anchored || (!original && !extended) || sprite.flags!=2u ||
        !(sprite.ta==1.f && sprite.ba==1.f && sprite.x1>sprite.x0 && sprite.y1>sprite.y0)) return false;
    const auto matches=[](float uv,float full,int px) {
        return std::abs(uv*full-float(px))<.001f;
    };
    const bool rot=matches(sprite.v0,float(height),132);
    const int y=rot ? 132 : 106;
    if (!matches(sprite.v0,float(height),y) || !matches(sprite.v1,float(height),y+22)) return false;
    for (int frame=0;frame<4;++frame) {
        const int x=217+27*frame;
        if (!matches(sprite.u0,float(width),x) || !matches(sprite.u1,float(width),x+24)) continue;
        const bool ripe=frame>=2;
        const int slot=(rot ? 2 : 0)+(ripe ? 1 : 0);
        mark=sprite;
        cut(mark,strata::reflections+slot*strata::size,strata::strip);
        const int t=int((clock.tick+(rot ? 42u : 0u))%120u);
        const float pulse=1.f-std::abs(t-60)/60.f;
        mark.tr=mark.tg=mark.tb=mark.br=mark.bg=mark.bb=1.f;
        mark.ta=(ripe ? .84f : .70f)+.15f*pulse*pulse*(3.f-2.f*pulse);
        mark.ba=.64f*mark.ta;
        return true;
    }
    return false;
}

} // namespace eidolith::lumen::waterlight
