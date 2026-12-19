// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <array>
#include <cstddef>
#include <cstdint>
namespace eidolith::strict_present {
class Retirement final {
    std::array<bool,16> pending_{};
    std::uint64_t generation_;
    bool everAcquired_=false;
    bool uncertain_=false, unproven_=false, acquired_=false, closing_=false;
public:
    explicit Retirement(std::uint64_t generation):generation_(generation) {}
    Retirement(const Retirement&)=delete;
    Retirement& operator=(const Retirement&)=delete;
    bool acquire() noexcept {
        if(closing_ || acquired_ || uncertain_) return false;
        acquired_=true;
        everAcquired_=true;
        return true;
    }
    bool noOwnershipStarted() const noexcept { return !everAcquired_ && !uncertain_; }
    bool pending(std::size_t index) const noexcept {
        return index < pending_.size() && pending_[index];
    }
    bool fenceObserved(std::size_t index) noexcept {
        if(!pending(index)) return false;
        pending_[index]=false;
        return true;
    }
    void presented(std::size_t index,bool accepted,bool fenced) noexcept {
        if(!acquired_ || index>=pending_.size() || !accepted || pending_[index]) {
            uncertain_=true;
            return;
        }
        if(fenced) pending_[index]=true; else unproven_=true;
        acquired_=false;
    }
    bool requestClose(std::uint64_t generation) noexcept {
        if(!generation_ || generation!=generation_) return false;
        closing_=true;
        return true;
    }
    bool canDestroy() const noexcept {
        if(!closing_ || acquired_ || uncertain_ || unproven_) return false;
        for(bool pending:pending_) if(pending) return false;
        return true;
    }
};
}
