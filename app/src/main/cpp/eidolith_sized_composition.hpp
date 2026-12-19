// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <cstdint>

namespace eidolith::sized_composition {
enum class Route { Canvas, ProbeOnly, AwaitWitness, QualifiedRegion };
struct Rect {
    std::int32_t left,top,right,bottom;
    constexpr bool equal(Rect r) const {
        return left==r.left&&top==r.top&&right==r.right&&bottom==r.bottom;
    }
};
struct Identity {
    std::uint64_t generation,artEpoch,frameRevision; // Exact owner-bound IDs.
    Rect viewRegion;
    constexpr bool valid() const {
        return generation!=0&&artEpoch!=0&&frameRevision!=0&&
            viewRegion.left<viewRegion.right&&viewRegion.top<viewRegion.bottom;
    }
    constexpr bool equal(Identity i) const {
        return generation==i.generation&&artEpoch==i.artEpoch&&frameRevision==i.frameRevision&&
            viewRegion.equal(i.viewRegion);
    }
};
struct Extent { std::uint32_t w,h; };
struct Surface {
    bool premultipliedAlphaSelected;
    bool transformIdentity;
    bool androidLayerNonOpaque;
    Extent packet,swapchain,androidBuffer;
    Rect actualAndroidRegion;
};
struct Witness {
    Identity identity;
    bool renderedExactRgba; // Current GPU readback, not merely a signaled fence.
    bool observedPremultipliedComposite; // Independent expected background + alpha samples.
};
constexpr bool sized(Identity id,Surface s) {
    const auto w=std::int64_t{id.viewRegion.right}-id.viewRegion.left;
    const auto h=std::int64_t{id.viewRegion.bottom}-id.viewRegion.top;
    return w>0&&w<=192&&h>0&&h<=128&&w==s.packet.w&&h==s.packet.h&&
        w==s.swapchain.w&&h==s.swapchain.h&&w==s.androidBuffer.w&&h==s.androidBuffer.h&&
        id.viewRegion.equal(s.actualAndroidRegion);
}
constexpr Route classify(bool optedIn,bool probeAvailable,Identity id,Surface s,Witness witness) {
    if(!optedIn||!probeAvailable||!id.valid()) return Route::Canvas;
    if(!s.premultipliedAlphaSelected||!s.transformIdentity||!s.androidLayerNonOpaque||!sized(id,s))
        return Route::ProbeOnly;
    if(!witness.identity.equal(id)||!witness.renderedExactRgba||!witness.observedPremultipliedComposite)
        return Route::AwaitWitness;
    return Route::QualifiedRegion;
}
}
