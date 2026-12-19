// SPDX-License-Identifier: Apache-2.0
#include "eidolith_frame_v1.h"

#include <algorithm>
#include <array>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <fstream>
#include <functional>
#include <limits>
#include <stdexcept>
#include <string>
#include <thread>
#include <vector>

namespace {
constexpr std::uint8_t sentinel = 0xA5;
using Bytes = std::vector<std::uint8_t>;

void require(bool ok, const char* message) {
    if (!ok) throw std::runtime_error(message);
}

std::uint16_t u16(const std::uint8_t* p) {
    return std::uint16_t(p[0]) | (std::uint16_t(p[1]) << 8);
}

Bytes fixture_from(const char* path) {
    std::ifstream source(path);
    std::string hex;
    source >> hex;
    require(hex.size() == 56, "EDL1 shared fixture must be an exact 28-byte frame");
    require(std::all_of(hex.begin(), hex.end(), [](char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
    }), "fixture bytes must be lowercase hex");
    Bytes fixture;
    for (std::size_t i = 0; i < hex.size(); i += 2) {
        fixture.push_back(static_cast<std::uint8_t>(std::stoul(hex.substr(i, 2), nullptr, 16)));
    }
    return fixture;
}

void golden(const Bytes& fixture) {
    std::array<std::uint8_t, 63> out{};
    out.fill(sentinel);
    // Unaligned output is part of the contract, not a requirement for C callers.
    auto* response = &out[1];
    const auto n = eidolith_frame_v1(fixture.data(), fixture.size(), response, out.size() - 1);
    require(n == 50, "golden draw frame length");
    const std::array<std::uint8_t, 50> expected = {{
        'E','D','F','1', 3,0, 2,0, 0xef,0xff,0xff,0xff, 65,0,0,0,
        6,0, 5,0, 0,0, 0,0, 0,0, 2,0, 3,0, 4,0, 5,0,
        0,3,5,4,3,6,
        1,0, 4,0, 3,0, 2,0, 5,0,
    }};
    require(std::equal(expected.begin(), expected.end(), response),
            "EDF1 differs from golden, including hidden-Lumen camouflage, order and offsets");
    require(out[0] == sentinel && std::all_of(response + n, out.data() + out.size(),
            [](auto byte) { return byte == sentinel; }), "output bounds were exceeded");
}

void rejection(const Bytes& fixture) {
    std::array<std::uint8_t, 128> out{};
    out.fill(sentinel);
    const auto before = out;
    auto bad = fixture;
    bad[0] = 'X';
    require(eidolith_frame_v1(bad.data(), bad.size(), out.data(), out.size()) ==
            EIDOLITH_FRAME_V1_BAD_PACKET, "unknown version");
    bad = fixture;
    bad[17] = 1;
    require(eidolith_frame_v1(bad.data(), bad.size(), out.data(), out.size()) ==
            EIDOLITH_FRAME_V1_BAD_PACKET, "non-Lumen ore flag");
    require(eidolith_frame_v1(fixture.data(), fixture.size() - 1, out.data(), out.size()) ==
            EIDOLITH_FRAME_V1_BAD_PACKET, "truncated input");
    bad = fixture;
    bad.push_back(0);
    require(eidolith_frame_v1(bad.data(), bad.size(), out.data(), out.size()) ==
            EIDOLITH_FRAME_V1_BAD_PACKET, "trailing input");
    require(eidolith_frame_v1(fixture.data(), fixture.size(), out.data(), 49) ==
            EIDOLITH_FRAME_V1_OUTPUT_TOO_SMALL, "short output");
    require(eidolith_frame_v1(nullptr, fixture.size(), out.data(), out.size()) ==
            EIDOLITH_FRAME_V1_BAD_BUFFER, "null input");
    require(eidolith_frame_v1(fixture.data(), fixture.size(), nullptr, out.size()) ==
            EIDOLITH_FRAME_V1_BAD_BUFFER, "null output");
    require(eidolith_frame_v1(fixture.data(), std::numeric_limits<std::size_t>::max(),
            out.data(), out.size()) == EIDOLITH_FRAME_V1_BAD_BUFFER, "unrepresentable capacity");
    require(out == before, "error wrote caller bytes");

    // One live object, with two overlapping subregions. Both are allocated so
    // this exercises the ABI's overlap guard without invoking dangling-pointer UB.
    auto storage = Bytes(128, sentinel);
    std::copy(fixture.begin(), fixture.end(), storage.begin());
    const auto original = storage;
    require(eidolith_frame_v1(storage.data(), fixture.size(), storage.data() + 16, 64) ==
            EIDOLITH_FRAME_V1_BAD_BUFFER, "overlapping packet and output");
    require(storage == original, "overlapping call overwrote its packet");
    require(eidolith_frame_v1(storage.data(), fixture.size(), storage.data() + 28, 64) == 50,
            "adjacent disjoint buffers must be accepted");
    require(std::equal(fixture.begin(), fixture.end(), storage.begin()), "input mutated");
}

// With an odd cell count the index section begins at an odd byte offset.
// Reuse one thread across empty, sparse and dense frames spanning all six batches.
void changing_batches() {
    constexpr std::size_t cells = 17 * 17;
    constexpr std::size_t start = EIDOLITH_FRAME_V1_HEADER_SIZE + cells;
    Bytes packet = {'E','D','L','1',17,0,17,0};
    packet.resize(16 + cells * 2);
    Bytes out(start + 2 * cells + 1);
    constexpr std::array<std::uint8_t, 8> tiles = {0,1,2,3,5,4,4,4};
    constexpr std::array<std::uint8_t, 8> ore = {0,0,0,0,0,1,2,0};
    constexpr std::array<std::uint8_t, 8> resolved = {0,1,2,3,4,5,6,3};
    for (std::size_t active : {289u, 0u, 1u, 257u, 3u, 289u}) {
        std::array<std::uint8_t, cells> expected{};
        for (std::size_t i = 0; i < cells; ++i) {
            const auto kind = i < active ? (i % 7) + 1 : 0;
            packet[16 + 2 * i] = tiles[kind];
            packet[17 + 2 * i] = ore[kind];
            expected[i] = resolved[kind];
        }
        const auto size = start + 2 * active;
        std::fill(out.begin(), out.end(), sentinel);
        require(eidolith_frame_v1(packet.data(), packet.size(), out.data(), size - 1) ==
                EIDOLITH_FRAME_V1_OUTPUT_TOO_SMALL, "accepted short odd frame");
        require(std::all_of(out.begin(), out.end(), [](auto b) { return b == sentinel; }),
                "short odd frame modified output");
        require(eidolith_frame_v1(packet.data(), packet.size(), out.data(), size) ==
                static_cast<int>(size), "wrong odd frame length");
        require(std::equal(expected.begin(), expected.end(), out.begin() + EIDOLITH_FRAME_V1_HEADER_SIZE),
                "incorrect dense material or hidden ore");
        std::size_t cursor = 0;
        for (std::size_t material = 1; material <= 6; ++material) {
            require(u16(&out[20 + 2 * (material - 1)]) == cursor, "wrong material offset");
            for (std::size_t i = 0; i < cells; ++i) {
                if (expected[i] != material) continue;
                require(u16(&out[start + 2 * cursor]) == i, "unstable or truncated draw index");
                ++cursor;
            }
        }
        require(cursor == active && u16(&out[32]) == active && out[size] == sentinel,
                "wrong final boundary");
    }
}

void largest() {
    Bytes input(EIDOLITH_FRAME_V1_MAX_INPUT);
    constexpr std::array<std::uint8_t, 8> header = {{'E','D','L','1',128,0,128,0}};
    std::copy(header.begin(), header.end(), input.begin());
    for (std::size_t i = 16; i < input.size(); i += 2) input[i] = 3;

    Bytes out(EIDOLITH_FRAME_V1_MAX_OUTPUT + 1, sentinel);
    require(eidolith_frame_v1(input.data(), input.size(), out.data(), out.size() - 1) ==
            EIDOLITH_FRAME_V1_MAX_OUTPUT, "full 128x128 viewport did not fit the ABI limit");
    constexpr std::size_t cells = 128 * 128;
    require(u16(&out[16]) == cells && u16(&out[18]) == cells, "maximum counts");
    require(u16(&out[24]) == 0 && u16(&out[26]) == cells, "maximum Stone range");
    require(out[34] == 3 && out[34 + cells - 1] == 3, "maximum material map");
    require(u16(&out[34 + cells]) == 0 &&
            u16(&out[34 + cells + 2 * (cells - 1)]) == cells - 1, "maximum draw indices");
    require(out.back() == sentinel, "maximum frame overran buffer");
}
}  // namespace

int main(int argc, char** argv) {
    try {
        require(argc == 2, "usage: frame_v1 ENGINE_FIXTURE");
        const auto fixture = fixture_from(argv[1]);
        golden(fixture);
        rejection(fixture);
        largest();
        changing_batches();
        std::thread a(golden, std::cref(fixture));
        std::thread b(golden, std::cref(fixture));
        a.join();
        b.join();
        golden(fixture);
        std::puts("EIDOLITH C++ FFI PASS: shared golden, limits, overlap, no writes on errors, thread-local reuse");
        return 0;
    } catch (const std::exception& error) {
        std::fprintf(stderr, "%s\n", error.what());
        return 1;
    }
}
