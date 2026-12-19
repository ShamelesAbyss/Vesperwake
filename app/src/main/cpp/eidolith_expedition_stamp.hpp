// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <cstddef>
#include <cstdint>

namespace eidolith::expedition_stamp {
// Strict QA metadata only; no shared Expedition art, EWS/EXP wire, or ANGLE consumer changes.
inline constexpr std::uint32_t marker=0x51415331u;
inline constexpr std::size_t firstWord=26,markerWord=30,markerEnd=32,pixels=8,rowWords=512;

constexpr bool tagShape(const std::uint32_t* row,std::size_t words) noexcept {
    return row&&words==rowWords&&row[14]>=pixels&&row[14]<=192&&row[15]>=1&&row[15]<=128;
}
constexpr std::uint32_t ticketWord(std::int64_t generation,std::int64_t serial,std::size_t i) noexcept {
    return static_cast<std::uint32_t>(static_cast<std::uint64_t>(i<2?generation:serial)>>(32*(i%2)));
}
constexpr bool tag(std::uint32_t* row,std::size_t words,std::int64_t generation,std::int64_t serial) noexcept {
    if(!tagShape(row,words)||generation<=0||serial<=0)return false;
    for(auto i=firstWord;i<markerEnd;++i)if(row[i]!=0)return false;
    for(std::size_t i=0;i<4;++i)row[firstWord+i]=ticketWord(generation,serial,i);
    row[markerWord]=marker;
    return true;
}
constexpr bool matches(const std::uint32_t* row,std::size_t words,
                       std::int64_t generation,std::int64_t serial) noexcept {
    if(!tagShape(row,words)||generation<=0||serial<=0||row[markerWord]!=marker||row[31]!=0)return false;
    for(std::size_t i=0;i<4;++i)if(row[firstWord+i]!=ticketWord(generation,serial,i))return false;
    return true;
}
constexpr std::uint32_t rgba(const std::uint32_t* row,std::size_t pixel) noexcept {
    const auto half=(row[firstWord+pixel/2]>>(16*(pixel%2)))&65535u;
    // Each encoded RGB level is 4 away from its neighbors, so two ±1 bands cannot overlap.
    return 0xff000000u|(1u+4u*(half&63u))|((1u+4u*((half>>6)&63u))<<8)|
           ((1u+4u*(half>>12))<<16);
}
} // namespace eidolith::expedition_stamp
