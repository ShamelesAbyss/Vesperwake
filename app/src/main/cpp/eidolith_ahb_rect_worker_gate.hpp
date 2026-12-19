// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "eidolith_ahb_atlas_copy_plan.hpp"
#include <array>
#include <cstdint>

namespace eidolith::ahb::rect_worker {
using namespace atlas_copy;
enum class State { fresh, inFlight, complete, external, released, poisoned };
enum class Fence { pending, complete, lost, unknown };
struct Producer { Key key{}; unsigned slot=2; };
class Gate final {
    struct Slot { State state=State::fresh; std::uint64_t serial=0; };
    std::array<Slot,2> slots_{};
    std::uint64_t generation_, art_, last_=0;
    unsigned running_=2;
    bool halted_=false;
public:
    constexpr Gate(std::uint64_t gen,std::uint64_t art):generation_(gen),art_(art){}
    constexpr Key key(unsigned i) const {
        return i<2 ? Key{generation_,art_,i+1,slots_[i].serial} : Key{};
    }
    constexpr State state(unsigned i) const { return i<2 ? slots_[i].state : State::poisoned; }
    constexpr bool admitted(unsigned i,std::uint64_t gen,std::uint64_t art,std::uint64_t serial) const {
        return !halted_ && running_==2 && i<2 && gen && art && gen==generation_ && art==art_ &&
            serial>last_ && (state(i)==State::fresh || state(i)==State::released);
    }
    constexpr bool submitted(unsigned i,std::uint64_t gen,std::uint64_t art,std::uint64_t serial) {
        if(!admitted(i,gen,art,serial)) return false;
        slots_[i]={State::inFlight,serial}; last_=serial; running_=i; return true;
    }
    constexpr void observed(Fence f) {
        if(running_>=2 || f==Fence::pending) return;
        if(f==Fence::complete) slots_[running_].state=State::complete;
        else { slots_[running_].state=State::poisoned; halted_=true; }
        running_=2;
    }
    constexpr Producer completed(unsigned i) const {
        return state(i)==State::complete ? Producer{key(i),i} : Producer{};
    }
    constexpr bool handoff(Producer p) {
        if(state(p.slot)!=State::complete || !key(p.slot).same(p.key)) return false;
        slots_[p.slot].state=State::external; return true;
    }
    // Only callable after a native owner signalled/waited the matching release fence.
    constexpr bool release(Producer p) {
        if(state(p.slot)!=State::external || !key(p.slot).same(p.key)) return false;
        slots_[p.slot].state=State::released; return true;
    }
    constexpr bool canRetire() const {
        for(const auto& s:slots_)
            if(s.state==State::inFlight || s.state==State::external || s.state==State::poisoned) return false;
        return true;
    }
    constexpr unsigned running() const { return running_; }
};
}
