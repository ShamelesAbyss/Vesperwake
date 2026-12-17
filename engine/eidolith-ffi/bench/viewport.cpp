// SPDX-License-Identifier: Apache-2.0
#include "eidolith_frame_v1.h"

#include <algorithm>
#include <array>
#include <chrono>
#include <cstdint>
#include <iomanip>
#include <iostream>
#include <stdexcept>
#include <string_view>
#include <thread>
#include <vector>

namespace {
using Clock = std::chrono::steady_clock;
using Packet = std::vector<uint8_t>;
struct Workload {
    const char* name;
    uint16_t width, height;
    std::vector<Packet> packets;
    std::vector<int> expected_lengths;
    std::vector<uint64_t> input_hashes;
    std::vector<uint64_t> expected_hashes;
    uint64_t workload_fingerprint;
};

void check(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
void le(Packet& bytes, uint32_t value, unsigned count) {
    for (unsigned i = 0; i < count; ++i) bytes.push_back((value >> (i * 8)) & 255U);
}
uint64_t hash_bytes(const uint8_t* bytes, size_t count) {
    uint64_t state = UINT64_C(14695981039346656037);
    for (size_t i = 0; i < count; ++i) state = (state ^ bytes[i]) * UINT64_C(1099511628211);
    return state;
}

Workload workload(const char* name, uint16_t width, uint16_t height,
                  unsigned positions, bool dense) {
    Workload work{name, width, height, {}, {}, {}, {}, UINT64_C(14695981039346656037)};
    for (uint32_t i = 0; i < positions; ++i) {
        const int32_t left = -47 + static_cast<int32_t>(i);
        const int32_t top = dense ? 200 : -8;
        Packet packet{'E', 'D', 'L', '1'};
        le(packet, width, 2);
        le(packet, height, 2);
        le(packet, static_cast<uint32_t>(left), 4);
        le(packet, static_cast<uint32_t>(top), 4);
        unsigned non_air = 0;
        for (int row = 0; row < height; ++row) {
            for (int col = 0; col < width; ++col) {
                const uint32_t x = static_cast<uint32_t>(left + col);
                const uint32_t y = static_cast<uint32_t>(top + row);
                const auto shape = ((x * 17U) ^ (x >> 3)) % 9U;
                const auto pattern = ((x * 2654435761U) ^ (y * 2246822519U)) % 97U;
                unsigned tile = dense ? 3 : (row < 7 + static_cast<int>(shape) ? 0 : 2);
                if (tile == 2 && row == 7 + static_cast<int>(shape)) tile = 1;
                if (tile != 0 && pattern < 7) tile = 4;
                if (dense && row == height - 1) tile = 5;
                packet.push_back(tile);
                packet.push_back(tile == 4 ? pattern % 3 : 0);
                if (tile) ++non_air;
            }
        }
        work.expected_lengths.push_back(EIDOLITH_FRAME_V1_HEADER_SIZE + width * height + 2 * non_air);
        const auto fingerprint = hash_bytes(packet.data(), packet.size());
        work.input_hashes.push_back(fingerprint);
        work.workload_fingerprint = (work.workload_fingerprint ^ fingerprint) * UINT64_C(1099511628211);
        work.packets.push_back(std::move(packet));
    }
    return work;
}

struct Observation { int written; uint64_t elapsed_ns; };
using Output = std::array<uint8_t, EIDOLITH_FRAME_V1_MAX_OUTPUT>;

Observation prepare(const Packet& packet, Output& output) {
    const auto start = Clock::now();
    const auto written = eidolith_frame_v1(packet.data(), packet.size(), output.data(), output.size());
    const auto end = Clock::now();
    const auto duration = std::chrono::duration_cast<std::chrono::nanoseconds>(end - start).count();
    check(duration >= 0, "steady clock moved backwards");
    return {written, static_cast<uint64_t>(duration)};
}

void check_length(const Workload& work, size_t position, int written) {
    check(written == work.expected_lengths.at(position), "unexpected frame size or FFI failure");
}

void set_reference(Workload& work) {
    Output output{};
    for (size_t p = 0; p < work.packets.size(); ++p) {
        const auto observed = prepare(work.packets[p], output);
        check_length(work, p, observed.written);
        check(std::equal(output.begin(), output.begin() + 4, "EDF1"), "missing EDF1 marker");
        work.expected_hashes.push_back(hash_bytes(output.data(), observed.written));
    }
}

void verify(const Workload& work, size_t p, const Output& output, int written) {
    check_length(work, p, written);
    check(hash_bytes(output.data(), written) == work.expected_hashes.at(p), "output mismatch");
}

uint64_t percentile(const std::vector<uint64_t>& sorted, size_t pct) {
    check(!sorted.empty() && pct > 0 && pct <= 100, "invalid percentile");
    const size_t rank = (sorted.size() * pct + 99) / 100;
    return sorted.at(rank - 1);
}

void summarize(const Workload& work, const char* phase, std::vector<uint64_t> samples) {
    std::sort(samples.begin(), samples.end());
    const auto microseconds = [](uint64_t ns) { return static_cast<double>(ns) / 1000.0; };
    std::cout << std::left << std::setw(21) << work.name << std::setw(13) << phase
              << std::right << std::setw(6) << samples.size() << std::fixed << std::setprecision(3)
              << std::setw(12) << microseconds(percentile(samples, 50))
              << std::setw(12) << microseconds(percentile(samples, 95))
              << std::setw(12) << microseconds(percentile(samples, 99)) << '\n';
}

void run(Workload& work, size_t cold_count, size_t warmup, size_t warm_count) {
    set_reference(work);
    Output output{};
    std::vector<uint64_t> cold;
    std::vector<uint64_t> warm;
    cold.reserve(cold_count);
    warm.reserve(warm_count);
    for (size_t i = 0; i < cold_count; ++i) {
        const size_t p = i % work.packets.size();
        Observation observed{};
        std::thread worker([&] { observed = prepare(work.packets[p], output); });
        worker.join();
        verify(work, p, output, observed.written);
        cold.push_back(observed.elapsed_ns);
    }
    // Each workload gets its own freshly warmed TLS buffers without influence
    // from earlier workloads in this process. Timing excludes launch and warm-up.
    std::exception_ptr failure;
    std::thread worker([&] {
        try {
            // Prime every position at least once, including the largest packet.
            for (size_t i = 0; i < warmup; ++i) {
                const size_t p = i % work.packets.size();
                const auto observed = prepare(work.packets[p], output);
                verify(work, p, output, observed.written);
            }
            for (size_t i = 0; i < warm_count; ++i) {
                const size_t p = i % work.packets.size();
                const auto observed = prepare(work.packets[p], output);
                verify(work, p, output, observed.written);
                warm.push_back(observed.elapsed_ns);
            }
        } catch (...) { failure = std::current_exception(); }
    });
    worker.join();
    if (failure) std::rethrow_exception(failure);
    const auto [min_out, max_out] = std::minmax_element(work.expected_lengths.begin(), work.expected_lengths.end());
    std::cout << "# " << work.name << ": " << work.width << "x" << work.height << ", "
              << work.packets.size() << " position(s), " << work.packets.front().size()
              << " input bytes, " << *min_out << ".." << *max_out << " output bytes, fingerprint=0x"
              << std::hex << work.workload_fingerprint << std::dec << '\n';
    summarize(work, "thread-cold", std::move(cold));
    summarize(work, "warmed", std::move(warm));
}

void verify_harness() {
    check(percentile({1, 2, 3, 4, 5}, 50) == 3, "p50 regression");
    check(percentile({1, 2, 3, 4, 5}, 99) == 5, "p99 regression");
    std::vector<uint64_t> ramp(100);
    for (size_t i = 0; i < ramp.size(); ++i) ramp[i] = i + 1;
    check(percentile(ramp, 95) == 95 && percentile(ramp, 99) == 99, "nearest rank regression");
    auto pan = workload("test", 48, 28, 16, false);
    const auto repeated = workload("test", 48, 28, 16, false);
    check(pan.workload_fingerprint == repeated.workload_fingerprint, "unstable fixture");
    auto unique_hashes = pan.input_hashes;
    std::sort(unique_hashes.begin(), unique_hashes.end());
    check(std::adjacent_find(unique_hashes.begin(), unique_hashes.end()) == unique_hashes.end(),
          "duplicate viewport packets");
    set_reference(pan);
    Output output{};
    auto observed = prepare(pan.packets.front(), output);
    verify(pan, 0, output, observed.written);
    output[0] ^= 1;
    bool rejected = false;
    try { verify(pan, 0, output, observed.written); }
    catch (const std::runtime_error&) { rejected = true; }
    check(rejected, "damaged frame accepted");
}
} // namespace

int main(int argc, char** argv) {
    try {
        check(argc == 1 || (argc == 2 && std::string_view(argv[1]) == "--self-test"),
              "usage: viewport_bench [--self-test]");
        verify_harness();
        if (argc == 2) {
            std::cout << "PASS: nearest-rank quantiles, deterministic/distinct packets, damaged frame rejection\n";
            return 0;
        }
        constexpr size_t cold_count = 128, warmup = 256, warm_count = 1024;
        std::cout << "# Host native viewport preparation; not Android frame or GPU timing\n"
                  << "# Each cold sample is first FFI use on a fresh thread in a running process.\n"
                  << "# " << warmup << " untimed calls per warmed workload. Nearest-rank quantiles.\n"
                  << "workload             phase             n     p50(us)     p95(us)     p99(us)\n";
        auto fixed = workload("fixed-surface", 48, 28, 1, false);
        auto pan = workload("pan-surface", 48, 28, 16, false);
        auto dense = workload("dense-max", 128, 128, 1, true);
        run(fixed, cold_count, warmup, warm_count);
        run(pan, cold_count, warmup, warm_count);
        run(dense, cold_count, warmup, warm_count);
        return 0;
    } catch (const std::exception& e) {
        std::cerr << "viewport benchmark: " << e.what() << '\n';
        return 2;
    }
}
