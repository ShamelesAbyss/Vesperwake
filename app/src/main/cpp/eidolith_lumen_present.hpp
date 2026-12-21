// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <cstdint>
#include <utility>

namespace eidolith::lumen {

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
