// SPDX-License-Identifier: Apache-2.0
#include "eidolith_ahb_admission.hpp"
#include <atomic>
#include <cassert>
#include <cstdio>
#include <thread>
using eidolith::ahb::Admission;
int main() {
    Admission owner;
    using Claim=Admission::Claim;
    assert(owner.tryClaim()==Claim::granted);
    std::atomic<int> phase{0};
    std::thread replacement([&] {
        assert(owner.tryClaim()==Claim::busy);
        assert(!owner.retire(false,true)); // old worker's ticket cannot be dropped.
        phase.store(1,std::memory_order_release);
        while(phase.load(std::memory_order_acquire)!=2) std::this_thread::yield();
        assert(owner.tryClaim()==Claim::granted);
        assert(!owner.retire(true,false)); // actual loss permanently quarantines.
    });
    while(phase.load(std::memory_order_acquire)!=1) std::this_thread::yield();
    assert(owner.retire(true,true)); // Only after old fence is safe to destroy.
    phase.store(2,std::memory_order_release);
    replacement.join();
    assert(owner.tryClaim()==Claim::quarantined);
    assert(!owner.claim()&&!owner.retire(false,true));
    std::puts("EIDOLITH_FIELD_HANDOVER_HOST_PASS: active, old retirement, replacement grant, permanent quarantine");
}
