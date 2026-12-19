// SPDX-License-Identifier: Apache-2.0
#include "../app/src/main/cpp/eidolith_direct_startup_trace.hpp"
using namespace eidolith::direct_trace;
constexpr bool isolated() {
    Trace t{};
    if(t.matches(1,0))return false;
    t.beginOpen(7);
    if(!t.matches(7,0)||t.matches(7,1)||t.value[stage]!=1)return false;
    t.value[requestedW]=128;t.value[swapFormat]=44;t.value[presentResult]=1000001003;
    t.beginFrame(7,1);
    if(!t.matches(7,1)||t.value[stage]!=14||t.value[presentResult]!=noResult||t.value[swapFormat]!=44||
       t.value[requestedW]!=128)return false;
    t.value[presentResult]=0;t.beginFrame(8,2);
    return t.matches(8,2)&&!t.matches(7,1)&&t.value[swapFormat]==0&&t.value[presentResult]==noResult;
}
static_assert(fields==27&&isolated());
int main() { return isolated()?0:1; }
