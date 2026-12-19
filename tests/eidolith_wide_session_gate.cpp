// SPDX-License-Identifier: Apache-2.0
#include "eidolith_wide_session_gate.hpp"
constexpr bool lifecycle() {
    using eidolith_wide_session::SessionGate;
    SessionGate a(7);
    if (a.reused() || a.ready(8,1) || a.ready(7,0) || a.consumed(7,1)) return false;
    if (!a.queued(7,1) || a.ready(7,2) || a.consumed(7,2) || a.consumed(8,1)) return false;
    if (!a.consumed(7,1) || a.consumed(7,1) || a.ready(7,1) || !a.reused()) return false;
    if (!a.queued(7,3) || !a.owns(7)) return false; // Latest packet may skip an old sequence.
    a.retire();
    if (a.ready(7,4) || a.consumed(7,3) || !a.owns(7)) return false;
    SessionGate b(8);
    if (b.ready(7,4) || b.consumed(7,3) || !b.queued(8,1) || !b.consumed(8,1)) return false;
    return !SessionGate(0).ready(0,1);
}
static_assert(lifecycle(), "unsafe Vulkan frame identity transition");
