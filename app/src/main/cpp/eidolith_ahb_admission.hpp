// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <atomic>
#include <cstdint>

namespace eidolith::ahb {
// The JNI thread's retained native call is its lease ticket. Only the
// thread owning that ticket may end an active call or quarantine the lab.
class Admission final {
public:
    enum class State : uint8_t { idle, active, quarantined };
    enum class Claim : uint8_t { granted, busy, quarantined };
    Claim tryClaim() noexcept {
        auto observed = State::idle;
        // On failure the same CAS reports the state responsible for refusal.
        // Do not classify via a second load after a concurrent retirement.
        if (state_.compare_exchange_strong(observed, State::active, std::memory_order_acq_rel))
            return Claim::granted;
        return observed == State::quarantined ? Claim::quarantined : Claim::busy;
    }
    bool claim() noexcept { return tryClaim() == Claim::granted; }
    bool retire(bool ownsWorkerTicket, bool reusable) noexcept {
        if (!ownsWorkerTicket)
            return state_.load(std::memory_order_acquire) == State::idle;
        auto active = State::active;
        const auto next = reusable ? State::idle : State::quarantined;
        return state_.compare_exchange_strong(active, next, std::memory_order_acq_rel) && reusable;
    }
    bool mayInitialize(bool ownsWitnessAdmission) const noexcept {
        const auto current = state_.load(std::memory_order_acquire);
        return ownsWitnessAdmission ? current == State::active : current == State::idle;
    }
private:
    std::atomic<State> state_{State::idle};
};
}  // namespace eidolith::ahb
