// SPDX-License-Identifier: Apache-2.0
#include "../app/src/main/cpp/eidolith_ews1.hpp"
using namespace eidolith::ews;
constexpr void put(std::uint8_t* p,std::uint32_t v) { for(int i=0;i<4;i++)p[i]=std::uint8_t(v>>(i*8)); }
constexpr auto sample() {
    std::array<std::uint8_t,392> a{};
    put(a.data(),0x31535745); put(a.data()+4,1); put(a.data()+8,1); put(a.data()+16,2);
    put(a.data()+24,3); put(a.data()+40,5); put(a.data()+48,32); put(a.data()+52,24);
    put(a.data()+56,284); put(a.data()+60,28); put(a.data()+64,12);
    put(a.data()+68,32); put(a.data()+72,24); put(a.data()+76,1);
    put(a.data()+80,std::uint32_t(-4)); put(a.data()+84,std::uint32_t(-4));
    put(a.data()+88,12); put(a.data()+92,12);
    for(int i=0;i<64;i++)put(a.data()+96+4*i,0xffffffff);
    put(a.data()+96+4*18,239);
    put(a.data()+352,std::uint32_t(-2)); put(a.data()+356,4);
    put(a.data()+360,10); put(a.data()+364,12);
    put(a.data()+368,1); put(a.data()+372,2); put(a.data()+376,1);
    put(a.data()+380,31); put(a.data()+384,10); put(a.data()+388,1);
    return a;
}
constexpr bool positive() {
    constexpr auto p=sample(); Frame f{};
    return decode(p.data(),p.size(),{1,2,3,0,5},f) && f.count==1 && f.items[0].x==0 &&
           f.items[0].id==239 && compose(f) && f.count==9 && f.items[8].w==7;
}
constexpr bool negative(unsigned pos,std::uint32_t val) {
    auto p=sample(); put(p.data()+pos,val); Frame f{}; f.count=7;
    return !decode(p.data(),p.size(),{1,2,3,0,5},f) && f.count==7;
}
static_assert(positive());
static_assert(negative(0,0));
static_assert(negative(4,2));
static_assert(negative(24,99));
static_assert(negative(56,0));
static_assert(negative(76,17));
static_assert(negative(88,13));
static_assert(negative(96+4*63,240));
static_assert(negative(360,32769));
static_assert(negative(372,0));
static_assert(negative(388,2));
static_assert([] { constexpr auto p=sample(); Frame f{}; return !decode(p.data(),p.size()-1,{1,2,3,0,5},f); }());
