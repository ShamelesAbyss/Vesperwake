// SPDX-License-Identifier: Apache-2.0
#include "eidolith_atlas_lease_state.hpp"
#include <cassert>
#include <cstdio>

int main() {
    using namespace eidolith::atlas;
    constexpr Epoch exact{4,9};
    LeaseState lease(exact);
    Ticket first, second, third, unaltered{999,false};
    assert(lease.claim({5,9}, true, unaltered) == Admission::staleEpoch);
    assert(lease.claim({4,8}, true, unaltered) == Admission::staleEpoch);
    assert(unaltered.serial == 999 && !unaltered.upload);
    assert(lease.claim(exact, false, first) == Admission::needSource);
    assert(lease.claim(exact, true, first) == Admission::granted && first.upload);
    assert(lease.claim(exact, false, second) == Admission::busy);
    assert(!lease.finish({first.serial, false}, Outcome::completed));
    assert(lease.finish(first, Outcome::notSubmitted) && !lease.uploaded());
    assert(!lease.finish(first, Outcome::completed));
    assert(lease.claim(exact, true, second) == Admission::granted && second.upload);
    assert(second.serial != first.serial);
    assert(lease.finish(second, Outcome::completed) && lease.uploaded());
    assert(lease.claim(exact, true, unaltered) == Admission::redundantSource);
    assert(lease.claim(exact, false, third) == Admission::granted && !third.upload);
    assert(!lease.finish(second, Outcome::completed));
    lease.retire();
    assert(!lease.drained() && !lease.uploaded());
    assert(lease.claim(exact, false, unaltered) == Admission::retired);
    assert(lease.finish(third, Outcome::completed) && lease.drained() && lease.retiring());
    assert(lease.claim(exact, true, unaltered) == Admission::retired);

    LeaseState losing(exact);
    assert(losing.claim(exact, true, first) == Admission::granted && first.upload);
    assert(losing.finish(first, Outcome::deviceLost) && losing.drained() && losing.retiring());
    assert(losing.claim(exact, true, unaltered) == Admission::retired);
    std::puts("EIDOLITH_RETAINED_ATLAS_LEASE_HOST_PASS: same epoch, one ticket, staged retry, stale reject and bounded loss retirement");
}
