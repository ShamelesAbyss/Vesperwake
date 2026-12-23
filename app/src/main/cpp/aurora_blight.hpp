// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "eidolith_corruption_visual.hpp" // Manus #137
namespace eidolith::aurora {
// One resolved simulation byte per tile, no raw mineral or gameplay queries.
// x,y are signed world pixels on the same grid as the underlying art.
inline corruption_visual::Rgba blight(std::uint32_t seed,std::int32_t x,std::int32_t y,
                                      std::uint8_t style) noexcept {
    using namespace corruption_visual;
    const auto intensity=style&15u;
    if (!intensity || (style&0xc0u)) return {};
    auto rgba=sample(seed,x,y,(style&16u)?Corruption::GildedRot:Corruption::Nullbloom,
                     (style&32u)?Age::Ascension:Age::Awakening);
    rgba.a=static_cast<std::uint8_t>((rgba.a*intensity+7u)/15u);
    return rgba;
}
}
