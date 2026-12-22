// SPDX-License-Identifier: Apache-2.0
#include "eidolith_display_intervals.hpp"
#include <cassert>
#include <cstdio>
int main() {
    using eidolith::lumen::DisplayIntervals;
    DisplayIntervals d;
    assert(d.report().n==0);
    uint64_t t=1000000;
    d.accept(1,t);
    d.accept(1,t);
    d.accept(2,0);
    d.accept(2,t-10);
    d.accept(4,t+=60000000);
    assert(!d.samples && d.invalid==3 && d.missing_ids==2);
    for(unsigned i=1; i<=100; ++i) d.accept(4+i,t+=i*1000000ULL);
    const auto r=d.report();
    assert(r.n==100 && r.median==50000 && r.p95==95000 && r.p99==99000);
    for(unsigned i=105; i<=344; ++i) d.accept(i,t+=8333333ULL);
    const auto warm=d.report();
    assert(warm.n==240 && warm.median==8333 && warm.p99==8333 && d.worst_us==100000);
    d={}; d.accept(1,t+900000000ULL);
    assert(!d.samples && d.worst_us==0);
    std::puts("Presentation timestamps: cold, reordered, missing, long gap, warm 120 Hz, swapchain reset passed");
}
