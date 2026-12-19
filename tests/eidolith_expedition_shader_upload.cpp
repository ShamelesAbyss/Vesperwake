// SPDX-License-Identifier: Apache-2.0
#include "../app/src/main/cpp/eidolith_wide_upload_scratch.hpp"
#include <cassert>

int main() {
    using eidolith_wide_upload::Scratch;
    constexpr std::size_t expeditionBytes=74492;
    Scratch<65536> legacy;
    assert(legacy.stage(58780)); // EXP2 build had previously fit.
    assert(!legacy.stage(expeditionBytes)); // EXP3 regression on the old common cap.
    assert(legacy.stage(65536)&&!legacy.stage(65540));
    Scratch<expeditionBytes> pinned;
    assert(!pinned.stagePinnedShader(0));
    assert(!pinned.stagePinnedShader(expeditionBytes-4)); // Aligned but unpinned.
    assert(!pinned.stagePinnedShader(expeditionBytes-1)); // Malformed byte count.
    assert(!pinned.stagePinnedShader(expeditionBytes+4));
    const auto words=pinned.stagePinnedShader(expeditionBytes);
    assert(words&&words.size()*sizeof(std::uint32_t)==expeditionBytes);
    assert(!pinned.stagePinnedShader(58780)); // Old pinned blob must not open as current.
    assert(!pinned.stagePinnedShader(expeditionBytes+65536));
    const auto reused=pinned.stagePinnedShader(expeditionBytes);
    assert(reused.data()==words.data());
}
