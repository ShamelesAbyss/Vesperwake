// SPDX-License-Identifier: Apache-2.0
#include "../app/src/main/cpp/eidolith_wide_session_gate.hpp"
#include "../app/src/main/cpp/eidolith_strict_present.hpp"
#include <cassert>

int main() {
    eidolith_wide_session::SessionGate gate(3);
    eidolith::strict_present::Retirement retirement(3);
    assert(!gate.discardUnobserved(3,1) && gate.queued(3,1));
    assert(retirement.acquire());
    retirement.presented(0,true,true);
    assert(gate.consumed(3,1));
    assert(gate.queued(3,2) && retirement.acquire());
    retirement.presented(1,true,true);
    assert(!gate.discardUnobserved(2,2) && !gate.discardUnobserved(3,1));
    assert(!gate.ready(3,3));
    assert(gate.discardUnobserved(3,2) && !gate.consumed(3,2));
    assert(retirement.pending(0) && retirement.pending(1));
    assert(gate.ready(3,3));
    gate.retire();
    assert(!gate.discardUnobserved(3,3) && retirement.requestClose(3) && !retirement.canDestroy());
    assert(retirement.fenceObserved(1) && !retirement.canDestroy());
    assert(retirement.fenceObserved(0) && retirement.canDestroy());
}
