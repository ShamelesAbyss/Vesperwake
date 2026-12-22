// SPDX-License-Identifier: Apache-2.0
#pragma once

// Only in the disposable x86 emulator comparison. One anonymous lifetime
// ordinal per host or renderer. No paths, handles, user data or per-frame IO.
#if defined(VESPER_RIVER_OWNERS)
#include <android/log.h>
#include <atomic>
#include <chrono>
#include <malloc.h>
namespace eidolith::lumen {
struct OwnerTrace {
    inline static std::atomic<unsigned> serial{0};
    inline static std::atomic<unsigned> events{0};
    const unsigned id=serial.fetch_add(1,std::memory_order_relaxed)+1;
    const char* const type;
    explicit OwnerTrace(const char* kind) noexcept:type(kind) { mark("new"); }
    OwnerTrace(const OwnerTrace&)=delete;
    OwnerTrace& operator=(const OwnerTrace&)=delete;
    ~OwnerTrace() noexcept { mark("gone"); }
    void mark(const char* action, size_t bytes=0) const noexcept {
        if(events.fetch_add(1,std::memory_order_relaxed)>=2048) return;
        const auto now=std::chrono::steady_clock::now().time_since_epoch();
        const auto ms=std::chrono::duration_cast<std::chrono::milliseconds>(now).count();
        const auto mem=mallinfo();
        __android_log_print(ANDROID_LOG_INFO,"RiverOwners","%lld %s %u %s %zu %zu",
            static_cast<long long>(ms),type,id,action,mem.uordblks,bytes);
    }
};
}
#define RIVER_ACCOUNT(kind) eidolith::lumen::OwnerTrace account{kind};
#define RIVER_AT(...) account.mark(__VA_ARGS__)
#define RIVER_HOST(...) host->account.mark(__VA_ARGS__)
#else
#define RIVER_ACCOUNT(kind)
#define RIVER_AT(...) ((void)0)
#define RIVER_HOST(...) ((void)0)
#endif
