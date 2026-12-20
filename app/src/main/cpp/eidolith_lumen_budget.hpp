// SPDX-License-Identifier: Apache-2.0
#pragma once

// Explicit overlay quad priority budget shared by LUMEN renderer and UBSan+ASan stress tests.
// Guarantees critical HUD, reticle, floating controls, and active modal menus NEVER drop
// even when cosmetic world quads exceed kMaxCosmeticOverlayQuads.

#include <cstdint>

namespace eidolith::lumen {

inline constexpr uint32_t kMaxCosmeticOverlayQuads = 3072u;
inline constexpr uint32_t kReservedCriticalHudQuads = 1024u;
inline constexpr uint32_t kTotalOverlayQuadBudget = kMaxCosmeticOverlayQuads + kReservedCriticalHudQuads; // 4096
inline constexpr uint32_t kQuadFlagCritical = 1u << 8;

struct OverlayBudgetStats {
    uint32_t cosmetic_accepted{0};
    uint32_t cosmetic_dropped{0};
    uint32_t critical_accepted{0};
    uint32_t critical_dropped{0};
};

// Filters an incoming stream of (cosmetic | critical) quads in original painter's order
// without letting cosmetic spikes starve reserved critical slots.
template <typename QuadT, typename OutFn>
inline OverlayBudgetStats applyOverlayBudget(
    const QuadT* quads,
    const uint32_t* flags,
    uint32_t count,
    OutFn&& emit) noexcept {
    OverlayBudgetStats stats{};
    for (uint32_t i = 0; i < count; ++i) {
        const bool is_critical = (flags[i] & kQuadFlagCritical) != 0u;
        if (is_critical) {
            if (stats.critical_accepted < kReservedCriticalHudQuads) {
                emit(quads[i], flags[i] & 0xFFu);
                ++stats.critical_accepted;
            } else {
                ++stats.critical_dropped;
            }
        } else {
            if (stats.cosmetic_accepted < kMaxCosmeticOverlayQuads) {
                emit(quads[i], flags[i] & 0xFFu);
                ++stats.cosmetic_accepted;
            } else {
                ++stats.cosmetic_dropped;
            }
        }
    }
    return stats;
}

} // namespace eidolith::lumen
