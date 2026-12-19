// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <array>
#include <cstdint>
#include <limits>

namespace eidolith::ahb::pair_bridge {
enum class Status : int {
    ready=0, pending=1, notWired=2, refused=3, unusable=4, stale=5, busy=6, mismatch=7
};
using Id=std::uint64_t;
enum class FrameState { unused, running, exposed, retired };
struct Identity {
    Id owner{},generation{},first{},second{};
    constexpr bool valid() const noexcept { return owner&&generation&&first&&second&&first!=second; }
    constexpr bool same(Identity p) const noexcept {
        return owner==p.owner&&generation==p.generation&&first==p.first&&second==p.second;
    }
};
class Gate final {
    Identity id_{};
    bool adopted_{}, failed_{};
    unsigned running_=2;
    std::array<FrameState,2> state_{};
public:
    explicit constexpr Gate(Identity id):id_(id){}
    constexpr bool offer(Identity i) const noexcept { return !adopted_&&!failed_&&id_.valid()&&id_.same(i); }
    constexpr bool adopt(Identity i) noexcept {
        if(!offer(i)) return false;
        adopted_=true;return true;
    }
    constexpr bool unpublishedAbort(Id owner,Id gen) const noexcept {
        return id_.valid()&&!adopted_&&owner==id_.owner&&gen==id_.generation;
    }
    constexpr bool draw(Id owner,Id gen,unsigned frame,Id backing) const noexcept {
        if(!adopted_||failed_||owner!=id_.owner||gen!=id_.generation||frame>=2||
           backing!=(frame==0?id_.first:id_.second)) return false;
        return running_==frame || (running_==2&&state_[frame]==FrameState::unused);
    }
    constexpr bool start(unsigned frame) noexcept {
        if(frame>=2||running_!=2||state_[frame]!=FrameState::unused||(frame==1&&state_[0]==FrameState::unused))
            return false;
        running_=frame;state_[frame]=FrameState::running;return true;
    }
    constexpr bool expose(unsigned frame) noexcept {
        if(frame>=2||running_!=frame||state_[frame]!=FrameState::running||failed_) return false;
        state_[frame]=FrameState::exposed;running_=2;return true;
    }
    constexpr bool retireVerified(unsigned frame,Id backing) noexcept {
        if(frame>=2||state_[frame]!=FrameState::exposed||backing!=(frame==0?id_.first:id_.second)) return false;
        state_[frame]=FrameState::retired;return true;
    }
    constexpr void fail() noexcept { failed_=true; }
    constexpr bool adopted() const noexcept { return adopted_; }
    constexpr FrameState frame(unsigned i) const noexcept { return i<2?state_[i]:FrameState::unused; }
    constexpr bool closeOwner(Id owner,Id gen) const noexcept { return adopted_&&owner==id_.owner&&gen==id_.generation; }
    constexpr bool nativeHoldsRetired() const noexcept {
        for(const auto s:state_) if(s==FrameState::exposed) return false;
        return true;
    }
};
}
