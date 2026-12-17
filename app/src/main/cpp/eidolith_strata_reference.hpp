#pragma once
#include "atlas_grid.hpp"
#include <algorithm>
#include <array>
#include <cstdint>

namespace eidolith::strata {
// Integer-only reference for the optional Vulkan material kernel. This is a
// small validation oracle, never a replacement for the shipping Canvas painter.
using Rgba = std::array<std::uint8_t, 4>;
using Rgb = std::array<int, 3>;
using Tiles = vesper::atlas::Tiles;
inline constexpr int atlas_side = 32;
inline constexpr std::uint8_t air = 0, moss = 1, lumen = 4, bedrock = 5;

constexpr auto material(const Tiles& tiles, int x, int y) noexcept -> std::uint8_t {
    return x < 0 || y < 0 || x >= 4 || y >= 4
        ? air : tiles[static_cast<std::size_t>(y * 4 + x)];
}
constexpr auto hash(unsigned x, unsigned y) noexcept -> std::uint32_t {
    auto h = static_cast<std::uint32_t>(x + 73u*y + 401u);
    h=(h^(h>>9u))*0x9e3779b1u;
    h=(h^(h>>13u))*0x85ebca77u;
    return h;
}
constexpr void mix(Rgb& color, const Rgb& add, int mult = 1) noexcept {
    for (std::size_t i = 0; i < color.size(); ++i) color[i] += add[i]*mult;
}
constexpr int magnitude(int value) noexcept { return value < 0 ? -value : value; }
constexpr Rgba pixel(const Tiles& tiles, int x, int y) noexcept {
    if (x < 0 || y < 0 || x >= atlas_side || y >= atlas_side) return {};
    constexpr Rgb base[]{{12,9,28},{54,78,70},{71,45,65},{37,35,59},{49,34,80},{24,21,40}};
    const int cx=x/8, cy=y/8, lx=x%8, ly=y%8;
    const auto id=material(tiles,cx,cy);
    if (id > bedrock) return {255,0,255,255};
    auto color=base[id];
    const auto grain=static_cast<int>(hash(x,y)&7u)-3;
    const auto coarse=static_cast<int>((hash(x/2,y/2)>>8u)&7u);
    if (id==air) {
        if (((x+3*y)&7)==0) mix(color,{2,2,5});
        mix(color,{1,1,2},y/10);
    } else {
        const bool exposed=material(tiles,cx,cy-1)==air;
        const auto ridge=(y+x/4+coarse/3)&7;
        mix(color,{grain,grain,grain});
        if (ridge==0) mix(color,{11,7,13});
        if (ridge==5) mix(color,{-7,-5,-8});
        if (lx==0 && material(tiles,cx-1,cy)==air) mix(color,{7,6,10});
        if (ly==0 && exposed) mix(color,{15,11,18});
        if (ly==7 && material(tiles,cx,cy+1)!=air) mix(color,{-6,-5,-8});
        if (id==moss && exposed) {
            const auto blade=(x*3+x/3)&3;
            if (ly==0 || (ly<=2 && blade!=0)) color={88+grain,123+grain,91+grain};
            if (ly==blade/2 && blade>=2) mix(color,{29,24,18});
        }
        if (id==lumen) {
            const auto axis=lx-4+(ly-4)/3;
            const auto stem=magnitude(axis)*2+magnitude(ly-4);
            if (stem<=4 && ly>0 && ly<7) {
                color=axis<=0?Rgb{163,103,210}:Rgb{103,66,160};
                if (axis==0 && ly<=4) color={211,158,249};
                if (ly==2 && axis==0) color={246,209,255};
            } else if (stem<=6) mix(color,{25,13,38});
        }
    }
    int light=0;
    if (material(tiles,cx-1,cy)==lumen) light+=std::max(0,3-lx);
    if (material(tiles,cx+1,cy)==lumen) light+=std::max(0,lx-4);
    if (material(tiles,cx,cy-1)==lumen) light+=std::max(0,3-ly);
    if (material(tiles,cx,cy+1)==lumen) light+=std::max(0,ly-4);
    mix(color,{10,5,14},std::min(light,4));
    return {static_cast<std::uint8_t>(std::clamp(color[0],0,255)),
            static_cast<std::uint8_t>(std::clamp(color[1],0,255)),
            static_cast<std::uint8_t>(std::clamp(color[2],0,255)),255};
}
}
