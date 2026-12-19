// SPDX-License-Identifier: Apache-2.0
#include "../app/src/main/cpp/eidolith_corruption_visual.hpp"
#include <array>
#include <cstdint>
#include <cstdio>
#include <stdexcept>
#include <vector>

namespace {
using namespace eidolith::corruption_visual;

void expect(bool valid, const char* reason) {
    if (!valid) throw std::runtime_error(reason);
}

auto render(std::uint32_t seed, std::int32_t left, std::int32_t top,
            int width, int height, Corruption kind, Age age) -> std::vector<Rgba> {
    std::vector<Rgba> pixels(static_cast<std::size_t>(width * height));
    for (int y = 0; y < height; ++y)
        for (int x = 0; x < width; ++x)
            pixels[static_cast<std::size_t>(y * width + x)] =
                sample(seed, left + x, top + y, kind, age);
    return pixels;
}

void verifySeamContinuity() {
    constexpr std::uint32_t seed = 0x71c0ffeeu;
    constexpr int width = 192, height = 96, part = 32;
    for (const auto kind : {Corruption::Nullbloom, Corruption::GildedRot}) {
        for (const auto age : {Age::Awakening, Age::Ascension}) {
            const auto complete = render(seed, -97, -33, width, height, kind, age);
            std::vector<Rgba> streamed(static_cast<std::size_t>(width * height));
            for (int chunkX = 0; chunkX < width; chunkX += part) {
                for (int chunkY = 0; chunkY < height; chunkY += part) {
                    const auto chunk = render(seed, -97 + chunkX, -33 + chunkY,
                                              part, part, kind, age);
                    for (int y = 0; y < part; ++y)
                        for (int x = 0; x < part; ++x)
                            streamed[static_cast<std::size_t>((chunkY + y) * width + chunkX + x)] =
                                chunk[static_cast<std::size_t>(y * part + x)];
                }
            }
            expect(streamed == complete, "procedural field changed across streamed chunk seams");
        }
    }
}

void verifyDistinctAndEvolvingFields() {
    constexpr std::uint32_t seed = 0xa57a1u;
    constexpr int left = -71, top = -53, width = 192, height = 128;
    const auto nullOld = render(seed, left, top, width, height, Corruption::Nullbloom, Age::Awakening);
    const auto nullNew = render(seed, left, top, width, height, Corruption::Nullbloom, Age::Ascension);
    const auto rotOld = render(seed, left, top, width, height, Corruption::GildedRot, Age::Awakening);
    const auto rotNew = render(seed, left, top, width, height, Corruption::GildedRot, Age::Ascension);
    std::size_t nullCoverage = 0, nullEvolved = 0, rotCoverage = 0, rotEvolved = 0;
    std::size_t distinct = 0;
    for (std::size_t i = 0; i < nullOld.size(); ++i) {
        nullCoverage += nullOld[i].a != 0;
        nullEvolved += nullNew[i].a != 0;
        rotCoverage += rotOld[i].a != 0;
        rotEvolved += rotNew[i].a != 0;
        distinct += nullOld[i] != rotOld[i];
    }
    expect(nullCoverage > 500 && rotCoverage > 500, "corruption field is too sparse to read visually");
    expect(nullEvolved > nullCoverage, "Nullbloom did not visibly expand after the Sundering");
    expect(rotEvolved > rotCoverage, "Gilded Rot did not visibly expand after the Sundering");
    expect(distinct > nullOld.size() / 3, "corruption types collapsed to the same visual identity");

    const auto none = render(seed, left, top, 8, 8, Corruption::None, Age::Ascension);
    for (const auto pixel : none) expect(pixel == Rgba{}, "no-corruption field was not transparent");
    expect(sample(seed, left, top, Corruption::Nullbloom, Age::Awakening) ==
           sample(seed, left, top, Corruption::Nullbloom, Age::Awakening),
           "same seed and world coordinate changed its sample");
    expect(sample(seed, left, top, Corruption::Nullbloom, Age::Awakening) !=
           sample(seed + 1u, left, top, Corruption::Nullbloom, Age::Awakening),
           "world seed did not affect procedural identity");
}

void verifyExtremeCoordinatesAndCompositing() {
    for (const auto kind : {Corruption::Nullbloom, Corruption::GildedRot}) {
        for (const auto age : {Age::Awakening, Age::Ascension}) {
            (void)sample(9, INT32_MIN, INT32_MIN, kind, age);
            (void)sample(9, INT32_MAX, INT32_MAX, kind, age);
        }
    }
    constexpr Rgba base{31, 41, 59, 255};
    expect(over(base, {}) == base, "transparent overlay changed the base color");
    constexpr Rgba opaque{220, 30, 70, 255};
    expect(over(base, opaque) == opaque, "opaque overlay did not replace the base color");
    const auto blended = over(base, Rgba{220, 30, 70, 128});
    expect(blended.a == 255 && blended.r > base.r && blended.b > base.b,
           "source-over compositing produced invalid opaque output");
}
}

int main() try {
    verifySeamContinuity();
    verifyDistinctAndEvolvingFields();
    verifyExtremeCoordinatesAndCompositing();
    std::puts("EIDOLITH_CORRUPTION_VISUAL_PASS: seeded identity, chunk seams, Sundering evolution, extremes, alpha");
    return 0;
} catch (const std::exception& error) {
    std::fprintf(stderr, "%s\n", error.what());
    return 1;
}
