// SPDX-License-Identifier: Apache-2.0
#include "eidolith_renderer_retirement.hpp"
#include <atomic>
#include <cassert>
#include <chrono>
#include <cstdio>
#include <thread>

int main() {
    using namespace std::chrono_literals;
    using Gate = eidolith::lumen::RendererRetirement;
    using Result = Gate::Result;
    Gate gate;
    Gate::Entry fresh, old, older;
    assert(gate.beforeStart(fresh, 0ms) == Result::clear);
    gate.begin(older);
    gate.begin(older);
    gate.begin(old);
    assert(gate.beforeStart(fresh, 0ms) == Result::deadline);
    gate.finish(old);
    gate.finish(old);
    gate.begin(old);
    assert(gate.beforeStart(old, 0ms) == Result::cancelled);
    assert(gate.beforeStart(fresh, 1ms) == Result::deadline);

    // Closing an incoming activity never waits for itself, even if
    // another retirement is still in flight.
    Gate::Entry cancelled;
    std::atomic<bool> started{false};
    std::thread cancelledThread([&] {
        started.store(true);
        assert(gate.beforeStart(cancelled, 2s) == Result::cancelled);
        gate.finish(cancelled);
    });
    while (!started.load()) std::this_thread::yield();
    gate.begin(cancelled);
    cancelledThread.join();
    assert(gate.beforeStart(fresh, 0ms) == Result::deadline);
    gate.finish(older);
    assert(gate.beforeStart(fresh, 0ms) == Result::clear);

    for (int i = 0; i < 64; ++i) {
        Gate::Entry retiring, incoming;
        std::atomic<bool> released{false};
        gate.begin(retiring);
        std::thread worker([&] {
            assert(gate.beforeStart(incoming, 2s) == Result::clear);
            assert(released.load());
        });
        std::this_thread::yield();
        released.store(true);
        gate.finish(retiring);
        worker.join();
    }
    std::puts("RENDERER_RETIREMENT_PASS overlapping=2 ordered=64 cancellation timeout idempotence");
}
