// SPDX-License-Identifier: Apache-2.0
#pragma once

#include "eidolith_lumen_budget.hpp"

#include <cstdint>

namespace eidolith::lumen {

inline constexpr int32_t kOverlayFloatsPerQuad = 16;

// Validate caller-supplied count and shape before acquiring any JNI array.
// Zero count needs no arrays; trailing capacity in reusable arrays is valid.
inline constexpr bool validOverlayPlane(
    int32_t quads, int32_t float_count, int32_t flag_count) noexcept {
    return quads >= 0 && static_cast<uint32_t>(quads) <= kTotalOverlayQuadBudget
        && float_count >= quads * kOverlayFloatsPerQuad
        && flag_count >= quads;
}

} // namespace eidolith::lumen
