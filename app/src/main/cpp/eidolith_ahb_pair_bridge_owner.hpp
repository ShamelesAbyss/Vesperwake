// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "eidolith_ahb_rect_worker_vk.hpp"
#include <memory>
namespace eidolith::ahb::pair_bridge {
// Implemented only by statically linked, explicitly selected diagnostic native sources.
// Must own the Vulkan device/queue and the canonical embedded shader's pipeline and layouts.
struct PinnedOwner {
    virtual ~PinnedOwner()=default;
    virtual rect_worker::Context context() const noexcept=0;
    virtual rect_worker::PinnedPipeline pipeline() const noexcept=0;
};
#if defined(VESPER_EIDOLITH_SURFACE_PAIR_PINNED) && VESPER_EIDOLITH_SURFACE_PAIR_PINNED
std::unique_ptr<PinnedOwner> openPinnedOwner(rect::Size,VkResult&);
#endif
}
