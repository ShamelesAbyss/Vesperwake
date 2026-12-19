// SPDX-License-Identifier: Apache-2.0
#include "../app/src/main/cpp/eidolith_ahb_pair_bridge_gate.hpp"
#include "../app/src/main/cpp/eidolith_ahb_pair_bridge_fixture.hpp"
#include <cassert>
using namespace eidolith::ahb::pair_bridge;
constexpr bool leases() {
    constexpr Identity i{7,9,83,89};
    Gate g(i);
    if(!g.offer(i)||g.offer({7,9,83,83})||!g.unpublishedAbort(7,9)||g.draw(7,9,0,83)) return false;
    if(!g.adopt(i)||g.adopt(i)||g.unpublishedAbort(7,9)||g.draw(7,9,1,83)||g.start(1)) return false;
    if(!g.draw(7,9,0,83)||!g.start(0)||g.draw(7,9,1,89)||g.retireVerified(0,83)) return false;
    if(!g.expose(0)||g.expose(0)||g.nativeHoldsRetired()||g.draw(7,9,0,83)) return false;
    if(!g.draw(7,9,1,89)||!g.start(1)||!g.expose(1)||g.retireVerified(0,89)) return false;
    return g.retireVerified(0,83)&&!g.nativeHoldsRetired()&&g.retireVerified(1,89)&&
           g.nativeHoldsRetired()&&!g.retireVerified(1,89)&&!g.closeOwner(7,8)&&g.closeOwner(7,9);
}
constexpr bool mismatch() {
    constexpr Identity i{1,2,3,4}; Gate g(i);
    if(!g.adopt(i)||!g.start(0)) return false;
    g.fail();
    return g.nativeHoldsRetired()&&!g.expose(0)&&!g.draw(1,2,0,3)&&!g.unpublishedAbort(1,2);
}
static_assert(leases()&&mismatch());
static_assert(oracle(0)[0]==224&&oracle(1)[0]==96&&oracle(0)[4*4+3]==128);
static_assert(oracle(0)[8*4+3]==0&&oracle(1)[4*4+3]==0);
int main() {
    std::array<std::uint32_t,eidolith::atlas_crop::AtlasWords> bank{};
    fillBank(bank);
    for(unsigned f=0;f<2;++f) {
        const auto p=packet(f);const auto a=oracle(f);
        assert(eidolith::atlas_crop::valid(p.data(),p.size()));
        for(unsigned y=0;y<height;++y) for(unsigned x=0;x<width;++x) {
            const auto index=eidolith::atlas_crop::sourceIndex(p.data(),x,y);
            assert(index>=0&&static_cast<std::size_t>(index)<bank.size());
            for(unsigned c=0;c<4;++c)
                assert(static_cast<std::uint8_t>(bank[index]>>(c*8))==a[(y*width+x)*4+c]);
        }
    }
}
