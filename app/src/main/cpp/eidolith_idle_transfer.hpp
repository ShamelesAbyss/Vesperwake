// SPDX-License-Identifier: Apache-2.0
#pragma once

#include <chrono>
#include <condition_variable>
#include <mutex>
#include <utility>

namespace eidolith::lumen {

// One object, one waiting producer, no queue. A consumer never waits for an
// object to become available. The retiring worker retains ownership on timeout.
// The lock protects both the slot and the pointed-to storage until the move.
template<class T>
class IdleTransfer {
    std::mutex mu;
    std::condition_variable done;
    T* waiting = nullptr;
public:
    bool offer(T& value, std::chrono::milliseconds lifetime) noexcept {
        std::unique_lock<std::mutex> lock(mu);
        if (waiting) return false;
        waiting = &value;
        if (done.wait_for(lock, lifetime, [&]{ return waiting != &value; })) return true;
        waiting = nullptr;
        return false;
    }
    bool take(T& value) noexcept {
        std::lock_guard<std::mutex> lock(mu);
        if (!waiting) return false;
        value = std::exchange(*waiting, T{});
        waiting = nullptr;
        // A subsequent producer might arrive before this one wakes.
        done.notify_all();
        return true;
    }
};


// A worker that has released its previous owner may accept one new owner.
// There is no queue. The caller keeps the job when no worker is parked.
// A timeout and a submission race only under the same lock.
template<class T>
class WaitingWorker {
    std::mutex mu;
    std::condition_variable ready;
    T* receiver = nullptr;
public:
    bool wait(T& job, std::chrono::milliseconds lifetime) noexcept {
        std::unique_lock<std::mutex> lock(mu);
        if (job || receiver) return false;
        receiver = &job;
        if (ready.wait_for(lock, lifetime, [&]{ return receiver != &job; })) return true;
        receiver = nullptr;
        return false;
    }
    bool submit(T& job) noexcept {
        if (!job) return false;
        std::lock_guard<std::mutex> lock(mu);
        if (!receiver) return false;
        *receiver = std::move(job);
        receiver = nullptr;
        ready.notify_all();
        return true;
    }
};

} // namespace eidolith::lumen
