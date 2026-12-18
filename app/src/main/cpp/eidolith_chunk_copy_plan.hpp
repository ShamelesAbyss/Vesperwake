// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <array>
#include <cstddef>
#include <cstdint>

namespace eidolith::chunk_copy {
constexpr int tile = 24, chunkTiles = 8, atlasCols = 16, tileCount = 240;
constexpr int atlasWidth = atlasCols * tile, atlasHeight = (tileCount / atlasCols) * tile;
constexpr int chunkSide = chunkTiles * tile;
constexpr std::size_t slotCount = chunkTiles * chunkTiles;
static_assert(tileCount % atlasCols == 0);
struct Copy { std::int32_t srcX, srcY, dstX, dstY; };
struct Plan { std::array<Copy, slotCount> boxes{}; std::uint32_t count{}; };

// Inputs are the tracked image extents. Invalid input leaves output untouched.
constexpr bool plan(const std::int32_t* ids, std::size_t idCount, int srcWidth, int srcHeight,
                    int dstWidth, int dstHeight, Plan& out) noexcept {
    if (!ids || idCount != slotCount || srcWidth != atlasWidth || srcHeight != atlasHeight ||
        dstWidth != chunkSide || dstHeight != chunkSide) return false;
    Plan next{};
    for (std::size_t i = 0; i < slotCount; ++i) {
        const auto id = ids[i];
        if (id == -1) continue;
        if (id < 0 || id >= tileCount) return false;
        next.boxes[next.count++] = { (id % atlasCols) * tile, (id / atlasCols) * tile,
            static_cast<std::int32_t>(i % chunkTiles) * tile,
            static_cast<std::int32_t>(i / chunkTiles) * tile };
    }
    out = next;
    return true;
}
}
