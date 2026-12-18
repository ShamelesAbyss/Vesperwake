// SPDX-License-Identifier: Apache-2.0
#pragma once
#if defined(VESPER_EIDOLITH_FIELD_EXPORT_TRACE)
#include <array>
#include <cstdint>
#include <time.h>

namespace eidolith::field_submit_timing {
enum class Stage : unsigned { destination, terrainQueue, atlas, commands, recording, submit, count };
inline constexpr auto count = static_cast<unsigned>(Stage::count);
struct Tape {
    std::array<std::int64_t, count> samples{};
    unsigned seen{};
    bool valid{true};
};
inline thread_local Tape* active = nullptr;
inline std::int64_t now() noexcept {
    timespec t{};
    if (clock_gettime(CLOCK_BOOTTIME, &t) != 0) return -1;
    return static_cast<std::int64_t>(t.tv_sec) * 1000000000 + t.tv_nsec;
}
template<class F>
auto track(Stage stage, F run) noexcept(noexcept(run())) -> decltype(run()) {
    auto* const tape = active;
    if (!tape) return run();
    const auto start = now();
    auto result = run();
    const auto end = now();
    const auto index = static_cast<unsigned>(stage);
    const auto bit = 1u << index;
    if (start < 0 || end < start || (tape->seen & bit)) tape->valid = false;
    else { tape->samples[index] = end - start; tape->seen |= bit; }
    return result;
}
}
#define EID_SUBMIT_TIMING(stage, ...) ::eidolith::field_submit_timing::track( \
    ::eidolith::field_submit_timing::Stage::stage, [&]() noexcept { return (__VA_ARGS__); })
#else
#define EID_SUBMIT_TIMING(stage, ...) (__VA_ARGS__)
#endif
