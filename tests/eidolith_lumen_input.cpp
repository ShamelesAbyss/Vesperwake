// SPDX-License-Identifier: Apache-2.0
#include "eidolith_lumen_input.hpp"

#include <cstdio>
#include <limits>
using namespace eidolith::lumen;

static_assert(validOverlayPlane(0, 0, 0));
static_assert(validOverlayPlane(1, kOverlayFloatsPerQuad, 1));
static_assert(validOverlayPlane(33, 1536 * kOverlayFloatsPerQuad, 1536));
static_assert(validOverlayPlane(kTotalOverlayQuadBudget,
    kTotalOverlayQuadBudget * kOverlayFloatsPerQuad, kTotalOverlayQuadBudget));
static_assert(!validOverlayPlane(-1, 0, 0));
static_assert(!validOverlayPlane(1, 15, 1));
static_assert(!validOverlayPlane(1, 16, 0));
static_assert(!validOverlayPlane(kTotalOverlayQuadBudget + 1,
    std::numeric_limits<int32_t>::max(), std::numeric_limits<int32_t>::max()));
static_assert(!validOverlayPlane(std::numeric_limits<int32_t>::max(),
    std::numeric_limits<int32_t>::max(), std::numeric_limits<int32_t>::max()));

int main() {
    std::puts("EIDOLITH_LUMEN_OVERLAY_INPUT_PASS");
}
