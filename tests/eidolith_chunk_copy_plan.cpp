// SPDX-License-Identifier: Apache-2.0
#include "eidolith_chunk_copy_plan.hpp"
#include <algorithm>
#include <array>
#include <cstdint>
#include <iostream>
#include <vector>

using namespace eidolith::chunk_copy;
#define CHECK(x) do { if (!(x)) { std::cerr << "copy plan condition failed: " #x "\n"; return 1; } } while(false)

int main() {
    std::array<std::int32_t, slotCount> source;
    source.fill(-1);
    Plan p;
    CHECK(plan(source.data(), source.size(), atlasWidth, atlasHeight, chunkSide, chunkSide, p) && !p.count);
    for (int id = 0; id < tileCount; ++id) {
        for (std::size_t slot = 0; slot < slotCount; ++slot) {
            source[slot] = id;
            CHECK(plan(source.data(), source.size(), atlasWidth, atlasHeight, chunkSide, chunkSide, p) && p.count == 1);
            const auto b = p.boxes[0];
            CHECK(b.srcX == id%atlasCols*tile && b.srcY == id/atlasCols*tile);
            CHECK(b.dstX == static_cast<int>(slot%chunkTiles)*tile && b.dstY == static_cast<int>(slot/chunkTiles)*tile);
            source[slot] = -1;
        }
    }
    const auto unchanged = p.boxes[0];
    source[19] = -2;
    CHECK(!plan(source.data(), source.size(), atlasWidth, atlasHeight, chunkSide, chunkSide, p));
    CHECK(p.count == 1 && p.boxes[0].srcY == unchanged.srcY && p.boxes[0].dstX == unchanged.dstX);
    CHECK(!plan(nullptr, source.size(), atlasWidth, atlasHeight, chunkSide, chunkSide, p));
    CHECK(!plan(source.data(), source.size()-1, atlasWidth, atlasHeight, chunkSide, chunkSide, p));
    CHECK(!plan(source.data(), source.size(), 448, 420, chunkSide, chunkSide, p));
    for (std::size_t i = 0; i < source.size(); ++i)
        source[i] = i%5 ? static_cast<std::int32_t>((i*31)%tileCount) : -1;
    CHECK(plan(source.data(), source.size(), atlasWidth, atlasHeight, chunkSide, chunkSide, p));
    std::vector<std::uint32_t> pixels(atlasWidth*atlasHeight);
    for (std::size_t i = 0; i < pixels.size(); ++i) {
        const std::uint32_t a = (i*17)%256;
        pixels[i] = (a<<24) | ((a/3)<<16) | (((a*2)/3)<<8) | a;
    }
    std::vector<std::uint32_t> simulated(chunkSide*chunkSide, 0);
    for (std::uint32_t i = 0; i < p.count; ++i) {
        const auto b = p.boxes[i];
        for (int y = 0; y < tile; ++y) {
            std::copy_n(pixels.begin() + (b.srcY+y)*atlasWidth+b.srcX, tile,
                        simulated.begin() + (b.dstY+y)*chunkSide+b.dstX);
        }
    }
    for(int y=0;y<chunkSide;++y) for(int x=0;x<chunkSide;++x) {
        const int id=source[(y/tile)*chunkTiles+x/tile];
        const auto expected=id<0 ? 0u : pixels[(id/atlasCols*tile+y%tile)*atlasWidth+id%atlasCols*tile+x%tile];
        CHECK(simulated[y*chunkSide+x]==expected);
    }
    std::cout << "EIDOLITH_CHUNK_TRANSFER_CPU_PASS: 15360 placements, 36864 pixels, exact alpha and empty slots\n";
}
