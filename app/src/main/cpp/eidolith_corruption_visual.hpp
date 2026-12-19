// SPDX-License-Identifier: Apache-2.0
#pragma once

#include <algorithm>
#include <array>
#include <cstdint>

namespace eidolith::corruption_visual {
struct Rgba {
    std::uint8_t r{}, g{}, b{}, a{};
    friend constexpr auto operator==(Rgba left, Rgba right) noexcept -> bool {
        return left.r == right.r && left.g == right.g && left.b == right.b && left.a == right.a;
    }
    friend constexpr auto operator!=(Rgba left, Rgba right) noexcept -> bool {
        return !(left == right);
    }
};

enum class Corruption : std::uint8_t { None, Nullbloom, GildedRot };
enum class Age : std::uint8_t { Awakening, Ascension };

namespace detail {
constexpr auto avalanche(std::uint32_t value) noexcept -> std::uint32_t {
    value ^= value >> 16u;
    value *= 0x7feb352du;
    value ^= value >> 15u;
    value *= 0x846ca68bu;
    return value ^ (value >> 16u);
}

constexpr auto hash(std::uint32_t seed, std::int32_t x, std::int32_t y,
                    std::uint32_t salt = 0u) noexcept -> std::uint32_t {
    const auto hx = avalanche(static_cast<std::uint32_t>(x) ^ seed ^ salt);
    const auto hy = avalanche(static_cast<std::uint32_t>(y) + 0x9e3779b9u + (seed << 1u));
    return avalanche(hx ^ ((hy << 13u) | (hy >> 19u)) ^ 0x85ebca6bu);
}

constexpr auto floorDiv(std::int32_t value, std::int32_t divisor) noexcept -> std::int32_t {
    const auto quotient = value / divisor;
    return quotient - (value % divisor < 0 ? 1 : 0);
}

constexpr auto magnitude(std::int64_t value) noexcept -> std::int64_t {
    return value < 0 ? -value : value;
}

constexpr auto clampCoordinate(std::int64_t value) noexcept -> std::int32_t {
    return static_cast<std::int32_t>(std::clamp(value,
        static_cast<std::int64_t>(INT32_MIN), static_cast<std::int64_t>(INT32_MAX)));
}

constexpr auto smooth(std::uint32_t value) noexcept -> std::uint32_t {
    const auto t = std::min(value, 255u);
    return (t * t * (765u - 2u * t) + 32512u) / 65025u;
}

constexpr auto lerp(std::uint32_t a, std::uint32_t b, std::uint32_t t) noexcept -> std::uint32_t {
    return (a * (255u - t) + b * t + 127u) / 255u;
}

constexpr auto valueNoise(std::uint32_t seed, std::int32_t x, std::int32_t y,
                          std::int32_t scale, std::uint32_t salt) noexcept -> std::uint32_t {
    const auto gx = floorDiv(x, scale);
    const auto gy = floorDiv(y, scale);
    const auto rx = static_cast<std::int64_t>(x) - static_cast<std::int64_t>(gx) * scale;
    const auto ry = static_cast<std::int64_t>(y) - static_cast<std::int64_t>(gy) * scale;
    const auto fx = smooth(static_cast<std::uint32_t>(rx * 255 / scale));
    const auto fy = smooth(static_cast<std::uint32_t>(ry * 255 / scale));
    const auto a = hash(seed, gx, gy, salt) & 255u;
    const auto b = hash(seed, gx + 1, gy, salt) & 255u;
    const auto c = hash(seed, gx, gy + 1, salt) & 255u;
    const auto d = hash(seed, gx + 1, gy + 1, salt) & 255u;
    return lerp(lerp(a, b, fx), lerp(c, d, fx), fy);
}

struct Site {
    std::int64_t x{};
    std::int64_t y{};
    std::uint32_t distance{};
    std::uint32_t identity{};
};

constexpr auto voronoi(std::uint32_t seed, std::int32_t x, std::int32_t y,
                       std::int32_t cellSize, std::uint32_t salt) noexcept
    -> std::array<Site, 2> {
    const auto cx = floorDiv(x, cellSize);
    const auto cy = floorDiv(y, cellSize);
    std::array<Site, 2> closest{{Site{0, 0, UINT32_MAX, 0}, Site{0, 0, UINT32_MAX, 0}}};
    for (std::int32_t oy = -1; oy <= 1; ++oy) {
        for (std::int32_t ox = -1; ox <= 1; ++ox) {
            const auto gx = cx + ox;
            const auto gy = cy + oy;
            const auto identity = hash(seed, gx, gy, salt);
            const auto sx = static_cast<std::int64_t>(gx) * cellSize + cellSize / 5 +
                static_cast<std::int64_t>((identity >> 4u) % static_cast<std::uint32_t>(cellSize * 3 / 5));
            const auto sy = static_cast<std::int64_t>(gy) * cellSize + cellSize / 5 +
                static_cast<std::int64_t>((identity >> 15u) % static_cast<std::uint32_t>(cellSize * 3 / 5));
            const auto dx = static_cast<std::int64_t>(x) - sx;
            const auto dy = static_cast<std::int64_t>(y) - sy;
            const auto distance = static_cast<std::uint32_t>(dx * dx + dy * dy);
            const Site candidate{sx, sy, distance, identity};
            if (distance < closest[0].distance) {
                closest[1] = closest[0];
                closest[0] = candidate;
            } else if (distance < closest[1].distance) {
                closest[1] = candidate;
            }
        }
    }
    return closest;
}

constexpr auto rotVein(std::uint32_t seed, std::int32_t x, std::int32_t y,
                       Age age) noexcept -> std::uint32_t {
    constexpr std::uint32_t salt = 0x47494c44u;
    const auto warpX = static_cast<std::int32_t>(valueNoise(seed, x, y, 52, salt + 1u)) - 127;
    const auto warpY = static_cast<std::int32_t>(valueNoise(seed, x, y, 52, salt + 2u)) - 127;
    const auto wx = clampCoordinate(static_cast<std::int64_t>(x) + warpX / 8);
    const auto wy = clampCoordinate(static_cast<std::int64_t>(y) + warpY / 8);
    const auto coarse = valueNoise(seed, wx, wy, 17, salt + 3u);
    const auto detail = valueNoise(seed, wx, wy, 6, salt + 4u);
    const auto ridge = static_cast<std::uint32_t>(magnitude(static_cast<int>(coarse) - 128));
    const auto width = age == Age::Ascension ? 19u : 12u;
    if (ridge <= width) return 255u - ridge * 4u;
    if (ridge <= width + 5u && detail > 188u) return 144u;
    return 0u;
}
} // namespace detail

/// A stable, world-coordinate anchored overlay pixel. Inputs are presentation
/// coordinates in pixels; sample adjacent regions with translated origins to
/// keep veins, crystal fractures and spores continuous across chunk boundaries.
constexpr auto sample(std::uint32_t seed, std::int32_t worldX, std::int32_t worldY,
                     Corruption kind, Age age) noexcept -> Rgba {
    if (kind == Corruption::None) return {};
    const auto evolved = age == Age::Ascension;
    if (kind == Corruption::Nullbloom) {
        constexpr std::uint32_t salt = 0x4e554c4cu;
        const auto cellSize = evolved ? 28 : 34;
        const auto sites = detail::voronoi(seed, worldX, worldY, cellSize, salt);
        const auto& nearest = sites[0];
        const auto seam = sites[1].distance - nearest.distance;
        const auto fracture = evolved ? 182u : 116u;
        const auto dx = static_cast<std::int64_t>(worldX) - nearest.x;
        const auto dy = static_cast<std::int64_t>(worldY) - nearest.y;
        const auto radius = evolved ? 11 : 8;
        const auto crystalCell = (nearest.identity & (evolved ? 3u : 7u)) == 0u;
        if (crystalCell && nearest.distance < static_cast<std::uint32_t>(radius * radius) &&
            dy >= -radius && dy <= radius) {
            const auto halfWidth = std::max(1, radius - static_cast<int>(detail::magnitude(dy)) / 2);
            if (detail::magnitude(dx) <= halfWidth) {
                if (dx == 0 && dy < radius / 2) return {224, 181, 255, static_cast<std::uint8_t>(evolved ? 242 : 220)};
                if (dx < 0) return {119, 71, 177, static_cast<std::uint8_t>(evolved ? 235 : 205)};
                return {59, 35, 101, static_cast<std::uint8_t>(evolved ? 232 : 200)};
            }
        }
        if (seam <= fracture) {
            const auto glow = static_cast<std::uint8_t>(std::min(255u, 112u + (fracture - seam) / 2u));
            if (seam < fracture / 3u) return {202, 140, 250, glow};
            return {105, 55, 157, static_cast<std::uint8_t>(glow * 3u / 4u)};
        }
        const auto haze = detail::valueNoise(seed, worldX, worldY, 58, salt + 1u);
        if (haze > (evolved ? 217u : 233u)) {
            return {34, 18, 57, static_cast<std::uint8_t>(evolved ? 61 : 38)};
        }
        return {};
    }

    if (kind == Corruption::GildedRot) {
        constexpr std::uint32_t salt = 0x47494c44u;
        const auto vein = detail::rotVein(seed, worldX, worldY, age);
        if (vein != 0u) {
            if (vein > 215u) return {255, 207, 91, static_cast<std::uint8_t>(evolved ? 231 : 208)};
            return {171, 94, 30, static_cast<std::uint8_t>(evolved ? 187 : 154)};
        }
        const auto cellSize = evolved ? 23 : 29;
        const auto sites = detail::voronoi(seed, worldX, worldY, cellSize, salt + 8u);
        const auto& site = sites[0];
        const auto dx = static_cast<std::int64_t>(worldX) - site.x;
        const auto dy = static_cast<std::int64_t>(worldY) - site.y;
        const auto radius = evolved ? 4 : 3;
        const auto sporeCell = (site.identity & (evolved ? 3u : 7u)) == 1u;
        if (sporeCell && site.distance <= static_cast<std::uint32_t>(radius * radius)) {
            if (site.distance <= 1u) return {255, 238, 171, static_cast<std::uint8_t>(evolved ? 245 : 222)};
            if ((dx + dy + static_cast<std::int32_t>(site.identity & 3u)) % 2 == 0)
                return {245, 174, 62, static_cast<std::uint8_t>(evolved ? 193 : 165)};
        }
        const auto spores = detail::valueNoise(seed, worldX, worldY, evolved ? 9 : 13, salt + 5u);
        if (spores > (evolved ? 216u : 235u)) {
            return {220, 146, 43, static_cast<std::uint8_t>(evolved ? 93 : 58)};
        }
        const auto haze = detail::valueNoise(seed, worldX, worldY, 61, salt + 6u);
        if (haze > (evolved ? 222u : 240u)) {
            return {98, 54, 23, static_cast<std::uint8_t>(evolved ? 54 : 34)};
        }
        return {};
    }
    return {};
}

/// Straight-alpha source-over composition, rounded to nearest byte.
constexpr auto over(Rgba under, Rgba overlay) noexcept -> Rgba {
    const auto sourceAlpha = static_cast<std::uint32_t>(overlay.a);
    const auto destinationAlpha = static_cast<std::uint32_t>(under.a);
    const auto alphaScaled = sourceAlpha * 255u + destinationAlpha * (255u - sourceAlpha);
    if (alphaScaled == 0u) return {};
    const auto channel = [=](std::uint8_t source, std::uint8_t destination) constexpr {
        const auto numerator = static_cast<std::uint32_t>(source) * sourceAlpha * 255u +
            static_cast<std::uint32_t>(destination) * destinationAlpha * (255u - sourceAlpha);
        return static_cast<std::uint8_t>((numerator + alphaScaled / 2u) / alphaScaled);
    };
    return {channel(overlay.r, under.r), channel(overlay.g, under.g),
            channel(overlay.b, under.b), static_cast<std::uint8_t>((alphaScaled + 127u) / 255u)};
}
} // namespace eidolith::corruption_visual
