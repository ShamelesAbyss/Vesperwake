// SPDX-License-Identifier: Apache-2.0
#include "../app/src/main/cpp/eidolith_ahb_rect_worker_gate.hpp"
using namespace eidolith::ahb::rect_worker;
constexpr bool simple() {
    Gate g(9,8);
    if(!g.canRetire() || g.admitted(0,1,8,1) || g.admitted(0,9,7,1) || g.admitted(2,9,8,1)) return false;
    if(!g.submitted(0,9,8,1) || g.canRetire() || g.admitted(1,9,8,2)) return false;
    g.observed(Fence::pending);
    if(g.completed(0).slot!=2 || g.handoff({{9,8,1,1},0})) return false;
    g.observed(Fence::complete);
    const auto p=g.completed(0);
    if(p.slot!=0 || !p.key.same({9,8,1,1}) || g.release(p)) return false;
    if(!g.handoff(p) || g.handoff(p) || g.canRetire() || g.admitted(0,9,8,2)) return false;
    if(!g.submitted(1,9,8,2)) return false;
    g.observed(Fence::complete);
    const auto q=g.completed(1);
    if(!g.handoff(q) || g.canRetire() || g.release({p.key,1})) return false;
    if(!g.release(p) || g.release(p) || !g.submitted(0,9,8,3)) return false;
    if(g.release(p)) return false;
    g.observed(Fence::complete);
    const auto r=g.completed(0);
    if(!g.handoff(r) || g.release(p) || !g.release(r) || !g.release(q) || !g.canRetire()) return false;
    return !g.admitted(0,9,8,3) && g.admitted(0,9,8,4);
}
constexpr bool fault(Fence f) {
    Gate g(9,8);
    if(!g.submitted(1,9,8,1)) return false;
    g.observed(f);
    return !g.canRetire() && g.completed(1).slot==2 && !g.admitted(0,9,8,2);
}
static_assert(simple());
static_assert(fault(Fence::unknown));
static_assert(fault(Fence::lost));
int main() { return simple() && fault(Fence::unknown) && fault(Fence::lost)?0:1; }
