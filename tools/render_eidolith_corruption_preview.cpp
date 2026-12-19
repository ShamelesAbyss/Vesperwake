// SPDX-License-Identifier: Apache-2.0
#include "../app/src/main/cpp/eidolith_corruption_visual.hpp"
#include <array>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <stdexcept>
#include <string_view>

namespace {
using namespace eidolith::corruption_visual;
constexpr int panelWidth = 192;
constexpr int panelHeight = 128;
constexpr int gutter = 4;
constexpr int imageWidth = panelWidth * 2 + gutter * 3;
constexpr int imageHeight = panelHeight * 2 + gutter * 3;
constexpr std::uint32_t seed = 0x71c0ffeeu;

constexpr std::array<Corruption, 4> kinds{{
    Corruption::Nullbloom, Corruption::Nullbloom,
    Corruption::GildedRot, Corruption::GildedRot,
}};
constexpr std::array<Age, 4> ages{{
    Age::Awakening, Age::Ascension, Age::Awakening, Age::Ascension,
}};

void writePixel(std::FILE* file, Rgba pixel) {
    const std::array<std::uint8_t, 3> rgb{{pixel.r, pixel.g, pixel.b}};
    if (std::fwrite(rgb.data(), 1, rgb.size(), file) != rgb.size())
        throw std::runtime_error("failed writing preview pixel");
}
}

int main(int argc, char** argv) try {
    if (argc != 2) {
        std::fprintf(stderr, "usage: %s output.ppm\n", argv[0]);
        return 2;
    }
    const auto path = std::string_view(argv[1]);
    auto* output = std::fopen(argv[1], "wb");
    if (!output) throw std::runtime_error("cannot open preview output");
    if (std::fprintf(output, "P6\n%d %d\n255\n", imageWidth, imageHeight) < 0)
        throw std::runtime_error("cannot write preview header");

    for (int y = 0; y < imageHeight; ++y) {
        for (int x = 0; x < imageWidth; ++x) {
            const bool gutterPixel = x < gutter || y < gutter ||
                x >= imageWidth - gutter || y >= imageHeight - gutter ||
                (x >= panelWidth + gutter && x < panelWidth + 2 * gutter) ||
                (y >= panelHeight + gutter && y < panelHeight + 2 * gutter);
            if (gutterPixel) {
                writePixel(output, {12, 12, 19, 255});
                continue;
            }
            const int column = x < panelWidth + 2 * gutter ? 0 : 1;
            const int row = y < panelHeight + 2 * gutter ? 0 : 1;
            const int index = row * 2 + column;
            const int localX = x - gutter - column * (panelWidth + gutter);
            const int localY = y - gutter - row * (panelHeight + gutter);
            const auto worldX = -320 + localX;
            const auto worldY = 192 + localY;

            // A layered twilight-stone substrate gives the transparent visual
            // fields enough contrast to read as part of a world, not stickers.
            const auto grain = detail::hash(seed ^ 0x53544f4eu, worldX / 3, worldY / 3) & 15u;
            const auto ridge = detail::valueNoise(seed, worldX, worldY, 31, 0x42415345u);
            const auto shade = static_cast<std::uint8_t>(16u + grain + ridge / 32u);
            const Rgba bedrock{shade, static_cast<std::uint8_t>(shade + 2u),
                               static_cast<std::uint8_t>(shade + 9u), 255};
            const auto overlay = sample(seed, worldX, worldY, kinds[static_cast<std::size_t>(index)],
                                        ages[static_cast<std::size_t>(index)]);
            writePixel(output, over(bedrock, overlay));
        }
    }
    if (std::fclose(output) != 0) throw std::runtime_error("cannot close preview output");
    std::fprintf(stderr, "C++ corruption preview written to %.*s (%dx%d, seed 0x%08x)\n",
                 static_cast<int>(path.size()), path.data(), imageWidth, imageHeight, seed);
    return 0;
} catch (const std::exception& error) {
    std::fprintf(stderr, "%s\n", error.what());
    return 1;
}
