// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "eidolith_chunk_copy_plan.hpp"

namespace eidolith::shale {
using namespace chunk_copy;
constexpr unsigned first = 96, count = 48;
constexpr std::size_t bytes = atlasWidth * atlasHeight * 4;
static_assert(tile == 24 && atlasCols == 16 && tileCount == 240);

// Cool fractured slate. A silhouette is determined by the already resolved N/E/S/W
// connections only. No seed, position, light, raw tile or ore data crosses this boundary.
constexpr unsigned fracture(unsigned variant, unsigned x, unsigned y) noexcept {
    // A periodic perimeter of anchor stones keeps the two sides of a join
    // identical. Interior fracture sites vary without touching those anchors.
    constexpr int sites[][3] = {
        {0,0,2},{11,0,3},{23,0,2},{0,7,3},{23,7,3},{0,16,2},{23,16,2},
        {0,23,2},{11,23,3},{23,23,2},
        {7,5,3},{16,6,2},{5,12,2},{12,10,4},{19,12,3},{9,17,3},{16,19,2}
    };
    int nearest=999, second=999, slope=0;
    unsigned tone=3;
    for (int i=0;i<17;++i) {
        const bool varied=i>=10;
        const int v=varied ? int(variant) : 0;
        const int dx=int(x)-sites[i][0]-(varied ? (i*3+v*7)%5-2 : 0);
        const int dy=int(y)-sites[i][1]-(varied ? (i*7+v*5)%3-1 : 0);
        const int ax=dx<0 ? -dx : dx, ay=dy<0 ? -dy : dy;
        const int distance=(ax*3+ay > ax+ay*5) ? ax*3+ay : ax+ay*5;
        if (distance<nearest) {
            second=nearest; nearest=distance;
            tone=varied ? 2u+unsigned((i*7+v*5)%5>1) : unsigned(sites[i][2]);
            slope=dy*3+dx;
        } else if (distance<second) second=distance;
    }
    const int gap=second-nearest;
    unsigned ink=gap<=1 ? 1 : gap<=4 && slope<0 ? tone+1 : slope>7 ? tone-1 : tone;
    if (x==0 || x==23) ink=(y==4 || y==12 || y==20) ? 1 : y<12 ? 3 : 2;
    if (y==0 || y==23) ink=(x==5 || x==17) ? 1 : x>5 && x<17 ? 3 : 2;
    if (x>1 && x<22 && y>1 && y<22) {
        const unsigned bits=(x*7919u+y*104729u+variant*37u)*0x45d9f3bu;
        const unsigned fleck=(bits^(bits>>16))&255u;
        if (slope<0 && gap<=5 && fleck>235) ink=5;
        if (slope>1 && fleck>244) ink=1;
    }
    return ink;
}

constexpr unsigned cut(unsigned mask, unsigned variant, unsigned x, unsigned y, unsigned ink) noexcept {
    // Resolve the outer cut over grain. Connected faces share a common
    // profile, including where a perpendicular exposed edge meets the seam.
    const unsigned lip = (x < 3 || x >= 21) ? 1 : ((x / 3 + variant) * 7 / 2) % 3;
    if ((!(mask & 4) && y == 23) || (!(mask & 2) && x == 23)) return 0;
    if (!(mask & 1) && !y) return lip == 0 ? 7 : 6;
    if (!(mask & 8) && !x) return 5;
    if (!(mask & 4) && y >= 22 - lip) return 1;
    if (!(mask & 2) && x == 22) return 1;
    if (!(mask & 1) && y <= lip + 1) return y == lip + 1 ? 4 : 5;
    if (!(mask & 8) && x == 1) return 4;
    if (!(mask & 4) && y >= 19 - lip && ink>2) return 2;
    if (!(mask & 1) && y <= 4 + lip && y > lip + 1 && ink>=3) return ink+1;
    if (!(mask & 8) && x<=4 && x>1 && ink>=3) return ink+1;
    return ink;
}

constexpr unsigned pigment(unsigned mask, unsigned variant, unsigned x, unsigned y) noexcept {
    return cut(mask,variant,x,y,fracture(variant,x,y));
}

// Caller owns an unpublished mutable staging copy. Never mutate a live atlas.
inline bool bake(std::uint8_t* bank, std::size_t length) noexcept {
    if (!bank || length != bytes) return false;
    constexpr unsigned palette[] = {0x100f22,0x24223a,0x2b2943,0x35334d,
                                    0x464660,0x586681,0x779899,0xb3d5c7};
    // 1728 bytes of bounded scratch amortize site evaluation across all masks.
    std::uint8_t plates[3][tile][tile]{};
    for (unsigned v=0; v<3; ++v) for (unsigned y=0; y<tile; ++y)
        for (unsigned x=0; x<tile; ++x) plates[v][y][x]=std::uint8_t(fracture(v,x,y));
    for (unsigned i = 0; i < count; ++i) {
        const unsigned ox = (first+i) % atlasCols * tile;
        const unsigned oy = (first+i) / atlasCols * tile;
        for (unsigned y = 0; y < tile; ++y) for (unsigned x = 0; x < tile; ++x) {
            const auto rgb = palette[cut(i/3, i%3, x, y, plates[i%3][y][x])];
            auto* dst = bank + 4*((oy+y)*atlasWidth + ox+x);
            dst[0] = std::uint8_t(rgb >> 16);
            dst[1] = std::uint8_t(rgb >> 8);
            dst[2] = std::uint8_t(rgb);
            dst[3] = 255;
        }
    }
    return true;
}
}
