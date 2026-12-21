// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <cstdint>
#include <utility>

namespace eidolith::lumen {

// Stored with the Vulkan proof while publishing status. The UI can ask
// for these eight counters on the same lock acquisition as the normal
// four-word proof. Never read the live worker fields from the UI thread.
struct PresentedCosts {
    int64_t gpu{-1};
    uint64_t queue{}, fence{}, build{}, acquire{}, record{}, submit{}, present{};

    void copy(int64_t* out, bool current) const noexcept {
        if (!out) return;
        out[0] = current ? gpu : -1;
        out[1] = current ? static_cast<int64_t>(queue) : 0;
        out[2] = current ? static_cast<int64_t>(fence) : 0;
        out[3] = current ? static_cast<int64_t>(build) : 0;
        out[4] = current ? static_cast<int64_t>(acquire) : 0;
        out[5] = current ? static_cast<int64_t>(record) : 0;
        out[6] = current ? static_cast<int64_t>(submit) : 0;
        out[7] = current ? static_cast<int64_t>(present) : 0;
    }
};

// Called under the producer lock. Hardware may not release a swapchain
// image for several refreshes. Recheck the single pending slot once, after
// acquisition. Never patch a newer camera onto older terrain or actors.
template<class Frame>
uint64_t takeNewerFrame(Frame& selected, Frame& pending,
                        uint64_t surface_epoch, bool transitioning) noexcept {
    if (transitioning || !selected.valid || !pending.valid ||
        selected.epoch != surface_epoch || pending.epoch != surface_epoch ||
        pending.enqueue_ns <= selected.enqueue_ns ||
        pending.view_w != selected.view_w || pending.view_h != selected.view_h)
        return 0;
    const auto saved = pending.enqueue_ns - selected.enqueue_ns;
    std::swap(selected, pending);
    pending.valid = false;
    return saved;
}

} // namespace eidolith::lumen
