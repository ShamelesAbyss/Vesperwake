#pragma once

#include <array>
#include <cstddef>
#include <cstdint>

namespace vesper::atlas {
inline constexpr std::size_t Side=4;
using Tiles=std::array<std::uint8_t,Side*Side>;
using PushRows=std::array<std::uint32_t,Side>;
inline constexpr std::uint32_t PushBytes=sizeof(PushRows);

static_assert(sizeof(Tiles)==16 && PushBytes==16,"terrain atlas push ABI is one uvec4");

constexpr PushRows packRows(const Tiles& tiles) noexcept {
    PushRows rows{};
    for(std::size_t i=0;i<tiles.size();++i)
        rows[i/Side]|=std::uint32_t{tiles[i]}<<((i%Side)*8);
    return rows;
}

constexpr Tiles unpackRows(const PushRows& rows) noexcept {
    Tiles tiles{};
    for(std::size_t i=0;i<tiles.size();++i)
        tiles[i]=static_cast<std::uint8_t>(rows[i/Side]>>((i%Side)*8));
    return tiles;
}

// Row-major material IDs. 255 deliberately exercises the shader's diagnostic magenta.
inline constexpr Tiles DiagnosticTiles{
    0,1,1,0, 2,2,4,2, 3,4,3,3, 5,5,5,255
};
inline constexpr PushRows DiagnosticRows=packRows(DiagnosticTiles);
static_assert(DiagnosticRows[0]==0x00010100u && DiagnosticRows[1]==0x02040202u &&
    DiagnosticRows[2]==0x03030403u && DiagnosticRows[3]==0xff050505u,
    "default Linux/Android atlas push constants must remain byte-for-byte compatible");
}
