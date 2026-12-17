// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "atlas_grid.hpp"
#include "eidolith_frame_v1.h"
#include <limits>

namespace eidolith::strata {
// Diagnostic-only projection: fully contained 4x4 world-coordinate crop of
// a caller-owned EDF1 packet. Invalid or partially available data returns
// false and leaves the previous push constants untouched. No renderer state.
inline bool frameRows(const std::uint8_t* frame, std::size_t size,
                      std::int32_t x, std::int32_t y,
                      vesper::atlas::PushRows& output) noexcept {
    if (!frame || size < EIDOLITH_FRAME_V1_HEADER_SIZE ||
        size > EIDOLITH_FRAME_V1_MAX_OUTPUT ||
        frame[0]!='E' || frame[1]!='D' || frame[2]!='F' || frame[3]!='1') return false;
    auto u16 = [](const std::uint8_t* p) -> std::size_t {
        return p[0] | (std::uint32_t{p[1]} << 8);
    };
    auto i32 = [](const std::uint8_t* p) -> std::int64_t {
        const auto raw=std::uint32_t{p[0]} | (std::uint32_t{p[1]}<<8) |
            (std::uint32_t{p[2]}<<16) | (std::uint32_t{p[3]}<<24);
        return raw <= 0x7fffffffu ? std::int64_t{raw} : std::int64_t{raw}-0x100000000ll;
    };
    const auto width=u16(frame+4), height=u16(frame+6);
    const auto left=i32(frame+8), top=i32(frame+12);
    const auto right=left+static_cast<std::int64_t>(width);
    const auto bottom=top+static_cast<std::int64_t>(height);
    constexpr auto side=static_cast<std::int64_t>(vesper::atlas::Side);
    if (!width || !height || width>128 || height>128 ||
        right>std::numeric_limits<std::int32_t>::max() ||
        bottom>std::numeric_limits<std::int32_t>::max() ||
        x<left || y<top || std::int64_t{x}+side>right || std::int64_t{y}+side>bottom) return false;
    const auto cells=u16(frame+16), draws=u16(frame+18);
    if (cells!=width*height || draws>cells ||
        size!=EIDOLITH_FRAME_V1_HEADER_SIZE+cells+2*draws ||
        u16(frame+20)!=0 || u16(frame+32)!=draws) return false;

    // Reconcile dense materials with each canonical increasing batch; this
    // rejects duplicates, omissions and inconsistent draw lists without a heap.
    const auto* dense=frame+EIDOLITH_FRAME_V1_HEADER_SIZE;
    const auto* indices=dense+cells;
    constexpr std::array<std::uint8_t,7> map{0,1,2,3,5,4,4};
    std::array<std::size_t,map.size()> counts{};
    for (std::size_t i=0; i<cells; ++i) {
        if (dense[i]>=map.size()) return false;
        ++counts[dense[i]];
    }
    std::size_t start=0;
    for (std::size_t id=1; id<map.size(); ++id) {
        const auto end=u16(frame+20+2*id);
        if (end<start || end>draws || end-start!=counts[id]) return false;
        std::size_t previous=0;
        for (auto j=start; j<end; ++j) {
            const auto index=u16(indices+2*j);
            if (index>=cells || (j>start && index<=previous) || dense[index]!=id) return false;
            previous=index;
        }
        start=end;
    }

    const auto dx=static_cast<std::size_t>(x-left), dy=static_cast<std::size_t>(y-top);
    vesper::atlas::Tiles tiles{};
    for (std::size_t row=0; row<vesper::atlas::Side; ++row)
        for (std::size_t col=0; col<vesper::atlas::Side; ++col)
            tiles[row*vesper::atlas::Side+col]=map[dense[(dy+row)*width+dx+col]];
    // EDF1 has already masked hidden Lumen as Stone. Current Strata renders the
    // same material for both visible Lumen variants; gameplay keeps them apart.
    output=vesper::atlas::packRows(tiles);
    return true;
}
}
