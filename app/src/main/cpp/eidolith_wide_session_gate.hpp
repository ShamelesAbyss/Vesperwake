// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <cstdint>

namespace eidolith_wide_session {
class SessionGate {
    const int64_t generation_;
    int64_t last_=0;
    bool awaiting_=false;
    bool stopped_=false;
public:
    explicit constexpr SessionGate(int64_t generation) : generation_(generation) {}
    constexpr bool owns(int64_t generation) const { return generation>0 && generation_==generation; }
    constexpr bool ready(int64_t generation, int64_t serial) const {
        return owns(generation) && !stopped_ && !awaiting_ && serial>last_;
    }
    constexpr bool queued(int64_t generation, int64_t serial) {
        if(!ready(generation,serial)) return false;
        last_=serial;
        awaiting_=true;
        return true;
    }
    constexpr bool consumed(int64_t generation, int64_t serial) {
        if(!owns(generation) || stopped_ || !awaiting_ || serial!=last_) return false;
        awaiting_=false;
        return true;
    }
    // Same logical debt release, distinct from caller attestations of observation.
    constexpr bool discardUnobserved(int64_t generation, int64_t serial) {
        return consumed(generation,serial);
    }
    constexpr void retire() { stopped_=true; }
    constexpr bool reused() const { return last_>0; }
};
}
