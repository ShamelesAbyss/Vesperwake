// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "eidolith_atlas_crop.hpp"
#include <array>

namespace eidolith::atlas_crop {
// The caller assigns a fresh, never-reused scope on owner recreation and
// serializes offers, revocation and Android completion on that owner.
struct RegionKey {
    std::uint64_t scope{}, viewport{}, world{}, art{};
    Rect destination{};
};
constexpr bool sameRegion(RegionKey a,RegionKey b) {
    return a.scope==b.scope&&a.viewport==b.viewport&&a.world==b.world&&a.art==b.art&&
        a.destination.l==b.destination.l&&a.destination.t==b.destination.t&&
        a.destination.r==b.destination.r&&a.destination.b==b.destination.b;
}
struct RegionImage {
    std::uint32_t width{}, height{}, layers{};
    bool rgba8888{}, gpuSampled{}, premultiplied{}, srgb{}, immutable{};
};
struct RegionTicket { std::uint64_t scope{}, serial{}; };
enum class ReuseEvidence { incomplete, producerAndCompositor };
constexpr ReuseEvidence retirementEvidence(bool producerReleased,bool compositorReleased) {
    return producerReleased&&compositorReleased ? ReuseEvidence::producerAndCompositor : ReuseEvidence::incomplete;
}

// Admission only. Holds one pending exact packet and one ready read-only serial.
// Does not own HardwareBuffers, certify fence evidence, or authorize reuse.
class RegionAdmission {
    std::array<std::uint32_t,Header+WordsPerChunk*MaxChunks> packet_{};
    std::size_t length_{};
    RegionKey key_{};
    std::uint64_t serial_{}, pending_{}, ready_{};
    bool sameFrame(RegionKey key,const std::uint32_t* words,std::size_t n) const {
        if(!words||!length_||!sameRegion(key_,key)||length_!=n) return false;
        for(std::size_t i=0;i<n;++i) if(packet_[i]!=words[i]) return false;
        return true;
    }
public:
    RegionAdmission()=default;
    RegionAdmission(const RegionAdmission&)=delete;
    RegionAdmission& operator=(const RegionAdmission&)=delete;
    RegionTicket offer(RegionKey key,const std::uint32_t* words,std::size_t n) {
        if(pending_||serial_==UINT64_MAX||!key.scope||!key.viewport||!key.world||!key.art||
            !key.destination.valid()||!valid(words,n)||words[2]==0||
            key.destination.r-key.destination.l!=words[0]||key.destination.b-key.destination.t!=words[1]) return {};
        // Conservative first slice: new issuance invalidates any previously ready region.
        ready_=0; key_=key; length_=n;
        for(std::size_t i=0;i<n;++i) packet_[i]=words[i];
        pending_=++serial_; return {key.scope,pending_};
    }
    void revoke() { ready_=0; length_=0; } // Keep worker backpressure until that exact ticket drains.
    bool complete(RegionTicket ticket,bool eligible,RegionKey current,const std::uint32_t* currentWords,
                  std::size_t currentLength,RegionImage image,bool producerReleased) {
        if(ticket.scope!=key_.scope||!ticket.serial||ticket.serial!=pending_) return false;
        pending_=0;
        if(!eligible||!producerReleased||!sameFrame(current,currentWords,currentLength)||
            image.width!=packet_[0]||image.height!=packet_[1]||image.layers!=1||!image.rgba8888||
            !image.gpuSampled||!image.premultiplied||!image.srgb||!image.immutable) return false;
        ready_=ticket.serial; return true;
    }
    bool canDraw(RegionTicket ticket,bool eligible,RegionKey current,
                 const std::uint32_t* currentWords,std::size_t currentLength) const {
        return eligible&&ticket.scope==key_.scope&&ticket.serial&&ticket.serial==ready_&&sameFrame(current,currentWords,currentLength);
    }
};
} // namespace eidolith::atlas_crop
