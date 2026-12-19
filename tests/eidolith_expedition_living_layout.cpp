// SPDX-License-Identifier: Apache-2.0
#include "../app/src/main/cpp/eidolith_expedition_wsi.hpp"
#include <array>
#include <cassert>
#include <cstring>

int main() {
    using namespace eidolith;
    std::array<std::uint8_t,392> packet{};
    auto write=[](auto& data,std::size_t byte,std::uint32_t value) {
        for(int i=0;i<4;++i)data[byte+i]=std::uint8_t(value>>(8*i));
    };
    const ews::Revision key{1,2,3,0,5};
    write(packet,0,0x31535745);write(packet,4,1);
    write(packet,8,1);write(packet,16,2);write(packet,24,3);write(packet,40,5);
    write(packet,48,32);write(packet,52,24);write(packet,56,284);write(packet,60,28);write(packet,64,12);
    write(packet,68,32);write(packet,72,24);write(packet,76,1);
    write(packet,88,64);write(packet,92,64);
    for(int i=0;i<64;++i)write(packet,96+4*i,0xffffffffu);
    write(packet,96,96); // Stone is the authoritative EWS1 selection.
    write(packet,360,8);write(packet,364,8);write(packet,372,5);
    std::array<std::uint8_t,expedition_wsi::companionBytes> companion{};
    std::memcpy(companion.data(),packet.data(),56);
    write(companion,56,0x31505845);write(companion,60,8);
    write(companion,112,4u<<17|0xff00u);
    expedition::Row row{};
    const auto freeze=[&] {return expedition_wsi::freeze(packet.data(),packet.size(),key,companion.data(),companion.size(),row);};
    assert(freeze());
    const auto exp1=row;
    assert(row[24]==0&&row[25]==0&&row[32]==(96u<<24|4u<<17|0xff00u|3u));

    companion.fill(0);
    std::memcpy(companion.data(),packet.data(),56);
    write(companion,56,0x32505845);write(companion,60,8);
    companion[112]=255; companion[113]=8; // Equivalent light and depth, still no material.
    write(companion,964,128|1u<<9|1u<<11);write(companion,968,2);
    constexpr std::uint32_t moss=91u|(107u<<9)|(1u<<21);
    constexpr std::uint32_t glass=114u|(108u<<9)|(1u<<18)|(1u<<20)|(1u<<21)|(1u<<25);
    write(companion,972,moss);write(companion,976,glass);
    assert(freeze());
    const auto exp2=row;
    assert(row[0]==exp1[0]&&row[32]==exp1[32]&&row[24]==2&&row[25]==6784);
    assert(row[457]==moss&&row[458]==glass);
    assert(row[470]==3&&row[471]==3&&row[472]==3&&row[473]==0);
    assert(row[511]==0);

    companion[32]^=1;assert(!freeze()&&row==exp2);companion[32]^=1;
    companion[113]=32;assert(!freeze()&&row==exp2);companion[113]=8;
    companion[962]=1;assert(!freeze()&&row==exp2);companion[962]=0;
    companion[1019]=1;assert(!freeze()&&row==exp2);companion[1019]=0;
    write(companion,968,11);assert(!freeze()&&row==exp2);write(companion,968,2);
    write(companion,972,moss|(1u<<20));assert(!freeze()&&row==exp2); // Non-Glassback spoof.
    write(companion,972,moss|(3u<<21));assert(!freeze()&&row==exp2);
    write(companion,972,moss);
    write(packet,96,0xffffffffu); // Mining removes material; metadata cannot reinsert ore.
    assert(freeze()&&row[32]==(4u<<17|0xff00u));
    assert(row[457]==moss&&row[458]==glass);
}
