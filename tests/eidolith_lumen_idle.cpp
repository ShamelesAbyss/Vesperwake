// SPDX-License-Identifier: Apache-2.0
#include "eidolith_idle_transfer.hpp"
#include <atomic>
#include <cassert>
#include <cstdio>
#include <memory>
#include <thread>

int main() {
    using namespace std::chrono_literals;
    using Core = std::unique_ptr<int>;
    eidolith::lumen::IdleTransfer<Core> handoff;
    Core main = std::make_unique<int>(42);
    assert(!handoff.offer(main, 1ms));
    assert(main && *main == 42);
    Core absent;
    assert(!handoff.take(absent));
    // Two overlapping producers simulate an activity returning to the menu
    // while a second switch starts. Each object has exactly one final owner.
    for (int index = 0; index != 48; ++index) {
        std::atomic<unsigned> arrived{0}, returned{0};
        auto give = [&](unsigned bit) {
            Core first = std::make_unique<int>(int(bit));
            arrived.fetch_add(1);
            if (!handoff.offer(first, 250ms)) {
                assert(first && *first == int(bit));
                returned.fetch_or(bit);
            } else assert(!first);
        };
        std::thread a(give,1), b(give,2);
        while(arrived.load() != 2) std::this_thread::yield();
        unsigned claimed = 0;
        const auto until = std::chrono::steady_clock::now() + 1s;
        while ((claimed | returned.load()) != 3) {
            assert(std::chrono::steady_clock::now() < until);
            Core item;
            if(handoff.take(item)) {
                assert(item && !(claimed & unsigned(*item)));
                claimed |= unsigned(*item);
            } else std::this_thread::yield();
        }
        a.join();
        b.join();
        assert((returned.load() & claimed) == 0);
        assert(!handoff.take(absent));
    }
    eidolith::lumen::WaitingWorker<Core> parked;
    assert(!parked.submit(main));
    assert(!parked.wait(main, 1ms) && main && *main == 42);
    assert(!parked.wait(absent, 1ms) && !absent);
    assert(!parked.submit(absent));
    std::atomic<unsigned> ran{0};
    std::thread worker([&] {
        for (int n = 1; n <= 96; ++n) {
            Core job;
            assert(parked.wait(job, 2s));
            assert(job && *job == n);
            ran.fetch_add(1);
        }
    });
    for (int n = 1; n <= 96; ++n) {
        auto job = std::make_unique<int>(n);
        auto deadline = std::chrono::steady_clock::now() + 2s;
        while (!parked.submit(job)) {
            assert(job && *job == n);
            assert(std::chrono::steady_clock::now() < deadline);
            std::this_thread::yield();
        }
        assert(!job);
    }
    worker.join();
    assert(ran == 96 && !parked.submit(main));
    for (int n = 0; n < 32; ++n) {
        std::atomic<unsigned> received{0};
        auto receive = [&] {
            Core job;
            if (parked.wait(job, 20ms)) {
                assert(job && *job == n);
                received.fetch_add(1);
            } else assert(!job);
        };
        std::thread a(receive), b(receive);
        auto job = std::make_unique<int>(n);
        bool accepted = parked.submit(job);
        a.join();
        b.join();
        assert(bool(job) != accepted && received == unsigned(accepted));
    }
    std::puts("Waiting worker, ownership, timeout and contention passed");
    std::puts("Idle transfer, expiry, contention and exclusive destruction passed");
}
