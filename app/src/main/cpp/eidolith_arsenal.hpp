// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <cstddef>
#include <cstdint>
#include "eidolith_habitat.hpp"

namespace eidolith::lumen::arsenal {
#include "arsenal_cells.inc"
constexpr unsigned shelf = 1280u;
constexpr unsigned origin = 512u;
constexpr unsigned rows = 512u;

constexpr bool valid() noexcept {
    uint32_t previous = 0;
    for (const auto pixel : ink) {
        const unsigned offset = pixel >> 12;
        if (offset <= previous || offset >= shelf * habitat::top) return false;
        previous = offset;
    }
    return sizeof(ink) <= 96000;
}
static_assert(valid(), "Arsenal shelf bounds or order");

// Install once, next to the original scene. The body/duel page begins on
// row 512. No decoder, new resource binding or draw-time allocation.
template<unsigned Width, unsigned Height>
inline void uploadEquipment(uint8_t* destination) noexcept {
    static_assert(Width >= origin + shelf && Height >= rows);
    for (const auto pixel : ink) {
        const unsigned i = pixel >> 12;
        auto* p = destination + ((i / shelf) * Width + origin + (i % shelf)) * 4u;
        p[0] = uint8_t(((pixel >> 8)&15u)*17u);
        p[1] = uint8_t(((pixel >> 4)&15u)*17u);
        p[2] = uint8_t((pixel&15u)*17u);
        p[3] = 255;
    }
}

// Shared upper-right shelf. An equipment rebuild may never consume a
// habitat row. Keep the renderer's existing single upload entry point.
template<unsigned Width, unsigned Height>
inline void upload(uint8_t* destination) noexcept {
    static_assert(origin==habitat::left && shelf==habitat::cols && habitat::top+habitat::rows==rows);
    uploadEquipment<Width,Height>(destination);
    habitat::upload<Width,Height>(destination);
}
} // namespace eidolith::lumen::arsenal
