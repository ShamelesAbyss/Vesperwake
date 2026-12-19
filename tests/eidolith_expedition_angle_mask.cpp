// SPDX-License-Identifier: Apache-2.0
#include "../app/src/main/cpp/eidolith_ews1.hpp"
#include "../app/src/main/cpp/expedition.hpp"
#include <array>
#include <cassert>
#include <cstring>

namespace {
void w(std::uint8_t* p,std::uint32_t v) { for(int i=0;i<4;++i)p[i]=std::uint8_t(v>>(8*i)); }
}
int main() {
    std::array<std::uint8_t,392> p{};
    const eidolith::ews::Revision key{1,2,3,0,5};
    w(p.data(),0x31535745);w(p.data()+4,1);
    w(p.data()+8,1);w(p.data()+16,2);w(p.data()+24,3);w(p.data()+40,5);
    w(p.data()+48,32);w(p.data()+52,24);w(p.data()+56,284);w(p.data()+60,28);w(p.data()+64,12);
    w(p.data()+68,32);w(p.data()+72,24);w(p.data()+76,1);
    w(p.data()+88,64);w(p.data()+92,64);
    for(int i=0;i<64;++i)w(p.data()+96+4*i,0xffffffffu);
    w(p.data()+96,96); // Already-resolved stone, never raw ore.
    w(p.data()+360,8);w(p.data()+364,8);w(p.data()+372,5);
    std::array<std::uint8_t,1812> e{};
    std::memcpy(e.data(),p.data(),56);w(e.data()+56,0x31505845);w(e.data()+60,8);
    w(e.data()+112,(4u<<17)|0xff00u); // light and depth only.
    eidolith::expedition::Row row{};
    auto run=[&]{return eidolith::expedition::prepare(p.data(),p.size(),key,e.data(),e.size(),row);};
    assert(run());
    assert(row[14]==32 && row[15]==24 && (row[32]&255u)==3 && row[32]>>24==96);
    const auto intact=row;
    e[112]=4; assert(!run() && row==intact); e[112]=0; // Companion cannot inject ore/material.
    e[115]=64; assert(!run() && row==intact); e[115]=0; // Nor inject an atlas ID.
    e[16]=99; assert(!run() && row==intact); e[16]=2; // Not a current tuple.
    w(e.data()+60,9); assert(!run() && row==intact); w(e.data()+60,8);
    w(p.data()+96,240); assert(!run() && row==intact); w(p.data()+96,96);
    assert(run() && row==intact);
}
