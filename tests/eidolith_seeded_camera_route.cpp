// SPDX-License-Identifier: Apache-2.0
#include "eidolith_frame_strata.hpp"
#include <cstdio>
#include <fstream>
#include <iterator>
#include <stdexcept>
#include <string>
#include <vector>

namespace {
void require(bool ok, const char* message) {
    if (!ok) throw std::runtime_error(message);
}
}

int main(int argc, char** argv) try {
    require(argc == 3, "expected EDL1 packet and scalar route oracle");
    std::ifstream packet(argv[1], std::ios::binary | std::ios::ate);
    const auto length = packet.tellg();
    require(length > 0 && length <= 32784, "missing or oversized EDL1 route packet");
    packet.seekg(0);
    const std::vector<std::uint8_t> input((std::istreambuf_iterator<char>(packet)), {});
    require(static_cast<std::streamoff>(input.size()) == length, "short EDL1 read");

    std::vector<std::uint8_t> output(EIDOLITH_FRAME_V1_MAX_OUTPUT);
    const auto written = eidolith_frame_v1(input.data(), input.size(), output.data(), output.size());
    require(written > 0, "native Rust rejected the seeded EDL1");
    std::ifstream oracle(argv[2]);
    std::int32_t left = 0, top = 0;
    std::string expected;
    int probes = 0;
    while (oracle >> left >> top >> expected) {
        require(++probes <= 5, "unbounded route");
        vesper::atlas::PushRows rows{};
        require(eidolith::strata::frameRows(output.data(), static_cast<std::size_t>(written),
                                           left, top, rows), "native crop rejected");
        std::string actual;
        for (auto tile : vesper::atlas::unpackRows(rows)) {
            require(tile <= 5, "invalid native Strata material");
            actual += '0';
            actual += static_cast<char>('0' + tile);
        }
        require(actual == expected, "native Strata materials differ from Kotlin oracle");
    }
    require(probes == 5 && oracle.eof(), "incomplete route");
    std::puts("EIDOLITH_SEEDED_ROUTE_PASS: generated world, Rust EDF1 and five native crop grids match");
    return 0;
} catch (const std::exception& error) {
    std::fprintf(stderr, "%s\n", error.what());
    return 1;
}
