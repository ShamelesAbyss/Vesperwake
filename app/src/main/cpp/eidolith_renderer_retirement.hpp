// SPDX-License-Identifier: Apache-2.0
#pragma once

#include <chrono>
#include <condition_variable>
#include <mutex>

namespace eidolith::lumen {

// Coordinates *final* renderer shutdown only. A paused activity, a resize
// and a detached surface keep their own device and never enter this set.
// No Vulkan handles, windows, threads or session data pass between owners.
class RendererRetirement final {
public:
    class Entry {
        friend class RendererRetirement;
        enum class State { active, closing, finished } state = State::active;
    public:
        Entry() = default;
        Entry(const Entry&) = delete;
        Entry& operator=(const Entry&) = delete;
    };
    enum class Result { clear, cancelled, deadline };

    void begin(Entry& e) noexcept {
        std::lock_guard<std::mutex> lock(mutex_);
        if (e.state != Entry::State::active) return;
        e.state = Entry::State::closing;
        ++closing_;
        // A pending replacement might itself have been closed.
        changed_.notify_all();
    }

    void finish(Entry& e) noexcept {
        std::lock_guard<std::mutex> lock(mutex_);
        if (e.state != Entry::State::closing) return;
        e.state = Entry::State::finished;
        --closing_;
        changed_.notify_all();
    }

    // Called once, on the incoming worker, before taking its session lock.
    // A slow driver must not block other worlds indefinitely. Reaching the
    // deadline never authorizes freeing anything owned by the old device.
    Result beforeStart(const Entry& e, std::chrono::milliseconds budget) noexcept {
        std::unique_lock<std::mutex> lock(mutex_);
        if (!changed_.wait_for(lock, budget, [&] {
            return closing_ == 0 || e.state != Entry::State::active;
        })) return Result::deadline;
        return e.state == Entry::State::active ? Result::clear : Result::cancelled;
    }

private:
    std::mutex mutex_;
    std::condition_variable changed_;
    unsigned closing_ = 0;
};

} // namespace eidolith::lumen
