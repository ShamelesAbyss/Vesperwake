// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "eidolith_ews1.hpp"
#include "expedition.hpp"

namespace eidolith::expedition_wsi {
constexpr std::size_t companionBytes=56+4*(14+expedition::cells);
constexpr std::size_t atlasLiveBytes=(448u*420u+324u*156u)*4u;
constexpr std::size_t atlasBytes=(expedition::rows-1)*512u*4u;
static_assert(companionBytes==1812&&atlasLiveBytes==954816&&atlasBytes==956416);
inline bool validAtlas(const std::uint8_t* bytes,std::size_t count) noexcept {
    if(!bytes||count!=atlasBytes)return false;
    for(std::size_t i=atlasLiveBytes;i<count;++i)if(bytes[i]!=0)return false;
    return true;
}
inline bool freeze(const std::uint8_t* packet,std::size_t size,ews::Revision revision,
                   const std::uint8_t* companion,std::size_t companionSize,expedition::Row& out) noexcept {
    return expedition::prepare(packet,size,revision,companion,companionSize,out);
}
}
