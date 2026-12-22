// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <algorithm>
#include <array>
#include <cstdint>

namespace eidolith::lumen {
// Worker-owned, per swapchain. Only actual display timestamps from the
// compositor qualify. Queue acceptance, repeated polls and unknown IDs do not.
struct DisplayIntervals {
    std::array<uint32_t,240> us{};
    uint64_t last_ns{}, missing_ids{}, invalid{}, samples{}, worst_us{};
    uint32_t id{}, slot{};
    void accept(uint32_t next, uint64_t ns) noexcept {
        if (!next || !ns) { ++invalid; return; }
        if (id) {
            if (next <= id || ns <= last_ns) { ++invalid; return; }
            const uint32_t skipped = next - id - 1;
            if (skipped) {
                // A compositor may omit records. Avoid inventing dropped frames.
                missing_ids += skipped;
            } else {
                const uint64_t diff = (ns-last_ns)/1000;
                worst_us = std::max(worst_us,diff);
                us[slot] = static_cast<uint32_t>(std::min<uint64_t>(diff,UINT32_MAX));
                slot = (slot+1)%us.size();
                ++samples;
            }
        }
        id=next;
        last_ns=ns;
    }
    struct Report { uint32_t n{}, median{}, p95{}, p99{}; };
    Report report() const noexcept {
        const auto n=static_cast<uint32_t>(std::min<uint64_t>(samples,us.size()));
        if (!n) return {};
        auto tmp=us;
        std::sort(tmp.begin(), tmp.begin()+n);
        return {n,tmp[(n-1)/2],tmp[(95*n-1)/100],tmp[(99*n-1)/100]};
    }
};
}
