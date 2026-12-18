// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <cstdint>

namespace eidolith::atlas {
struct Epoch {
    std::uint64_t art{}, surface{};
    constexpr bool operator==(Epoch next) const noexcept { return art == next.art && surface == next.surface; }
};
enum class Admission { granted, busy, staleEpoch, retired, needSource, redundantSource };
enum class Outcome { notSubmitted, completed, deviceLost };
struct Ticket { std::uint64_t serial{}; bool upload{}; };

// Single serialized Vulkan queue thread and single admitted copy. No spin,
// locks, memory allocation or clocks. The owning Vulkan layer supplies outcomes
// from the actual command submission and fence, not from consumer/UI readiness.
class LeaseState {
public:
    constexpr explicit LeaseState(Epoch owner) noexcept : owner_(owner) {}

    constexpr Admission inspect(Epoch epoch, bool hasSource) const noexcept {
        if (retiring_) return Admission::retired;
        if (!owner_.art || !owner_.surface || !(owner_ == epoch)) return Admission::staleEpoch;
        if (active_) return Admission::busy;
        if (!uploaded_ && !hasSource) return Admission::needSource;
        if (uploaded_ && hasSource) return Admission::redundantSource;
        return Admission::granted;
    }

    constexpr Admission claim(Epoch epoch, bool hasSource, Ticket& ticket) noexcept {
        const auto allowed = inspect(epoch, hasSource);
        if (allowed != Admission::granted) return allowed;
        // Saturation retires rather than making a stale worker ticket reusable.
        if (serial_ == UINT64_MAX) { retiring_ = true; return Admission::retired; }
        active_ = ++serial_;
        ticket = {active_, !uploaded_};
        return Admission::granted;
    }

    constexpr bool owns(Ticket ticket) const noexcept {
        return active_ != 0 && active_ == ticket.serial && ticket.upload == !uploaded_;
    }
    constexpr bool finish(Ticket ticket, Outcome outcome) noexcept {
        if (!owns(ticket)) return false;
        if (outcome == Outcome::deviceLost) retiring_ = true;
        if (outcome == Outcome::completed && ticket.upload) uploaded_ = true;
        active_ = 0;
        if (retiring_) uploaded_ = false;
        return true;
    }

    constexpr void retire() noexcept {
        retiring_ = true;
    }
    constexpr bool drained() const noexcept { return active_ == 0; }
    constexpr bool retiring() const noexcept { return retiring_; }
    constexpr bool uploaded() const noexcept { return uploaded_ && !retiring_; }

private:
    Epoch owner_;
    std::uint64_t serial_{}, active_{};
    bool uploaded_{}, retiring_{};
};
} // namespace eidolith::atlas
