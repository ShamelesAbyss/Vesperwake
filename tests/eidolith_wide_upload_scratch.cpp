// SPDX-License-Identifier: Apache-2.0
#include "../app/src/main/cpp/eidolith_wide_upload_scratch.hpp"
#include <algorithm>
#include <array>
#include <cassert>
#include <cstdio>
#include <cstdlib>
#include <limits>
#include <new>

namespace {
bool failNextArrayAllocation;
unsigned allocationAttempts;
}

void* operator new[](std::size_t bytes) {
    ++allocationAttempts;
    if (failNextArrayAllocation) {
        failNextArrayAllocation = false;
        throw std::bad_alloc{};
    }
    if (auto* const result = std::malloc(bytes)) return result;
    throw std::bad_alloc{};
}
void operator delete[](void* data) noexcept { std::free(data); }
void operator delete[](void* data,std::size_t) noexcept { std::free(data); }

int main() {
    eidolith_wide_upload::Scratch<65536> shader;
    eidolith_wide_upload::Scratch<68*1024> packet;
    for (std::size_t invalid : {0u, 3u, 65540u}) assert(!shader.stage(invalid));
    assert(!packet.stage(68*1024+4));
    assert(!packet.stage(std::numeric_limits<std::size_t>::max()));
    assert(!packet.stage(static_cast<std::size_t>(-4)));
    assert(allocationAttempts==0);
    auto first=packet.stage(4952);
    assert(first.size()==1238);
    std::fill_n(first.data(),first.size(),0x5au);
    auto same=packet.stage(4952);
    assert(same.data()==first.data() && same[1237]==0x5a);
    assert(allocationAttempts==1);
    failNextArrayAllocation = true;
    try {
        (void)packet.stage(4956);
        assert(false && "expected growth failure");
    } catch (const std::bad_alloc&) {}
    assert(allocationAttempts==2);
    auto afterFailure=packet.stage(4952);
    assert(afterFailure.data()==same.data() && afterFailure[1237]==0x5a);
    assert(allocationAttempts==2);
    auto shorter=packet.stage(3964);
    assert(shorter.data()==same.data() && shorter.size()==991);
    std::fill_n(shorter.data(),shorter.size(),0x37u);
    assert(shorter[990]==0x37);
    auto largest=packet.stage(68*1024);
    assert(largest && largest.size()==68*1024/4);
    assert(packet.stage(4952).data()==largest.data());
    assert(!packet.stage(4953));
    assert(packet.stage(4952).data()==largest.data());
    auto fullShader=shader.stage(65536);
    assert(fullShader && fullShader.size()==16384 && fullShader.data()!=largest.data());
    assert(shader.stage(20).data()==fullShader.data());
    assert(allocationAttempts==4); // Initial packet, failed growth, full packet, full shader.
    // 7 header words, 129 horizontal and vertical edges, 128x128 materials,
    // and 25 non-overlapping clip descriptors of four words each.
    constexpr std::size_t maxPacketBytes=(7+129+129+128*128+25*4)*sizeof(std::uint32_t);
    static_assert(maxPacketBytes==66996 && maxPacketBytes<=68*1024);
    assert(packet.stage(maxPacketBytes).size()==maxPacketBytes/4);
    assert(allocationAttempts==4);
    std::puts("EIDOLITH_WIDE_UPLOAD_SCRATCH_PASS: bounded high-water reuse, exact spans, invalid and failure paths");
}
