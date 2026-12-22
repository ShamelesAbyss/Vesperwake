// SPDX-License-Identifier: Apache-2.0
#pragma once

#include <cstdint>

namespace eidolith::lumen::beds {

// Presentation word only. Plain Prisma IDs and the -1 hole are unchanged.
struct Bed {
    int tile;
    unsigned material;
    bool contact;
    unsigned fill = 0;
};
constexpr Bed unpack(int raw) noexcept {
    if (raw < 0 || !(raw & 0x4000)) return {raw, 0, false};
    const int tile = raw & 255;
    const unsigned kind = (unsigned(raw) >> 8) & 31u;
    const unsigned fill = kind == 1 && tile >= 240 && tile < 255 ? unsigned(tile-239) : 0;
    return {tile == 255 || fill ? -1 : tile, kind, (raw & 0x2000) != 0, fill};
}

// Pigment and cut follow the ordered CosmoMatter discriminants. A contact is
// light catching a new bed, never an outline around every block.
enum class Cut { still, pool, hot, earth, split, prism, grain, bark, vapor };
struct Ink { unsigned rgb; Cut cut; };
constexpr Ink stone[] = {
    {0, Cut::still},        {0x58dfda, Cut::pool},  {0xff7a40, Cut::hot},
    {0xcb8a73, Cut::earth}, {0xaaa1ca, Cut::split}, {0xbaf7fb, Cut::prism},
    {0xfa8e94, Cut::grain}, {0xefbd83, Cut::grain}, {0x9ea2ef, Cut::prism},
    {0x997ec8, Cut::split}, {0x796586, Cut::still}, {0x93b872, Cut::earth},
    {0xb27e55, Cut::earth}, {0xe58273, Cut::split}, {0xb3a987, Cut::grain},
    {0xb4a1a3, Cut::grain}, {0x908162, Cut::earth}, {0xe4d9b7, Cut::split},
    {0x7891b0, Cut::split}, {0x856689, Cut::split}, {0x65d4d6, Cut::prism},
    {0xffcea0, Cut::grain}, {0xc99356, Cut::bark},  {0x785758, Cut::bark},
    {0xc4e3df, Cut::vapor}, {0x92849e, Cut::vapor}, {0x9d78b4, Cut::pool},
    {0xc8eb78, Cut::hot},   {0xc76459, Cut::split}, {0xa58e92, Cut::grain},
    {0xec9c3b, Cut::prism}, {0xbd91a5, Cut::split}
};
static_assert(sizeof(stone) / sizeof(Ink) == 32);

// The visibility nibble still controls discovery. Lift only the displayed
// value of earth and stone. Keep open faces readable in a shaft when the
// personal light has moved away, with headroom for an installed lamp.
constexpr float shade(bool deep, unsigned level, float day, bool lip = false) noexcept {
    const float t = float(level & 15u) / 15.f;
    if (!deep) {
        const float sky = .72f + .28f * day + t * .20f;
        return sky > 1.f ? 1.f : sky;
    }
    const float floor = lip ? .71f : .62f;
    return floor + (1.f - floor) * t;
}

// Reflected lamp and spring light, encoded separately from visibility.
// Keep the alpha gradient and existing quad budget.
template<class Q>
void reflect(Q& q, unsigned code) noexcept {
    if (!code || code > 7u) return;
    const bool blue = code >= 4;
    const float t = blue ? (code-3)*.25f : code/3.f;
    const float r = t*(blue ? .03f : .36f);
    const float g = t*(blue ? .26f : .17f);
    const float b = t*(blue ? .32f : .035f);
    q.tr += (1.f-q.tr)*r; q.tg += (1.f-q.tg)*g; q.tb += (1.f-q.tb)*b;
    q.br += (1.f-q.br)*r*.57f; q.bg += (1.f-q.bg)*g*.57f; q.bb += (1.f-q.bb)*b*.57f;
}

// For a solid, modify its atlas quad and optionally add one inset. For a
// liquid use two translucent bands. No extra sampler, allocation or clock.
template<class Q>
unsigned illuminate(Bed b, Q& base, Q* marks, unsigned remaining, float light) noexcept {
    if (b.material == 0 || b.material >= 32) return 0;
    const auto pigment = stone[b.material];
    const auto cut = pigment.cut;
    const float r = float(pigment.rgb >> 16) / 255.f;
    const float g = float((pigment.rgb >> 8) & 255) / 255.f;
    const float z = float(pigment.rgb & 255) / 255.f;
    const float w = base.x1 - base.x0, h = base.y1 - base.y0;
    if (w < 1 || h < 1) return 0;
    if (b.tile < 0) {
        if (!remaining || (cut != Cut::pool && cut != Cut::vapor)) return 0;
        const bool mist = cut == Cut::vapor;
        const float t = .28f + light * .56f;
        const float y = b.fill ? base.y1 - h*(b.fill/15.f)
                               : base.y0 + ((b.contact && !mist) ? h * .16f : 0.f);
        marks[0] = Q{base.x0,y,base.x1,base.y1,0,0,0,0,
            r*t,g*t,z*t,mist ? .04f : .49f,
            r*t*.30f,g*t*.54f,z*t*.86f,mist ? .14f : .63f,0u};
        if ((!b.contact && (!b.fill || b.fill==15)) || remaining < 2 || mist) return 1;
        const float cap = b.fill && b.fill<2 ? h*.04f : h*.09f;
        marks[1] = Q{base.x0,y,base.x1,y+cap,0,0,0,0,
            r*t,g*t,z*t,.93f, r*t,g*t,z*t,.36f,0u};
        return 2;
    }
    if (cut == Cut::still || cut == Cut::pool || cut == Cut::vapor) return 0;
    const float gain = b.contact ? .84f : .72f;
    base.tr *= gain + r*.5f; base.tg *= gain + g*.5f; base.tb *= gain + z*.5f;
    base.br *= .59f + r*.48f; base.bg *= .59f + g*.48f; base.bb *= .59f + z*.48f;
    const unsigned variant = unsigned(b.tile) % 3u;
    if (!remaining || (!b.contact && cut != Cut::hot && variant != 1)) return 0;
    float x = .0f, y = .0f, span = 1.f, depth = .085f;
    if (!b.contact || cut == Cut::prism || cut == Cut::bark) {
        x = .14f + variant*.19f; y = .18f + variant*.11f;
        span = cut == Cut::split ? .46f : .20f;
        if (cut == Cut::prism || cut == Cut::bark) {
            span = .085f; depth = .41f;
        }
    } else if (cut == Cut::grain || cut == Cut::earth) {
        x = variant*.12f; span = .74f;
    }
    const float gleam = cut == Cut::hot ? .98f : (b.contact ? .78f : .40f);
    const float strength = cut == Cut::hot ? 1.f : light;
    marks[0] = Q{base.x0+x*w,base.y0+y*h,base.x0+(x+span)*w,base.y0+(y+depth)*h,0,0,0,0,
        r*strength,g*strength,z*strength,gleam, r*strength,g*strength,z*strength,.03f,0u};
    return 1;
}
} // namespace eidolith::lumen::beds
