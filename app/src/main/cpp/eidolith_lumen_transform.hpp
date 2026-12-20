// SPDX-License-Identifier: Apache-2.0
#pragma once

// Pure C++17 authoritative coordinate transforms for LUMEN Direct Vulkan.
//
// Boundaries & Units:
//  1. World space: tile coordinates (wx, wy), +X right, +Y down (independent of display rotation).
//  2. View space: Android View logical pixels (vx, vy) in [0, viewW] x [0, viewH], +X right, +Y down.
//     originX = viewW * 0.5 - camX * unit
//     originY = viewH * 0.5 - camY * unit
//  3. Presentation (swapchain) space: physical swapchain image pixels oriented by
//     `caps.currentTransform` (`VkSurfaceTransformFlagBitsKHR`).
//
// Pre-rotation convention in Vulkan clip space (NDC x, y in [-1, 1], +Y down in Vulkan):
//   When Android's display compositor applies `preTransform` (rotate clockwise by theta
//   from swapchain image to physical display), the vertex shader must apply the matching
//   2x2 pre-rotation matrix so the compositor displays the upright View space image.
//   Let (nx, ny) be logical View NDC with +X right, +Y down:
//     Identity (0 deg)   : ( nx,  ny)
//     Rotate90 (90 deg)  : (-ny,  nx)
//     Rotate180 (180 deg): (-nx, -ny)
//     Rotate270 (270 deg): ( ny, -nx)
//   HorizontalMirror* negates nx before applying the rotation.

#include <cmath>
#include <cstdint>

namespace eidolith::lumen {

enum class SurfaceTransform : uint32_t {
    Identity = 0x00000001u,
    Rotate90 = 0x00000002u,
    Rotate180 = 0x00000004u,
    Rotate270 = 0x00000008u,
    HorizontalMirror = 0x00000010u,
    HorizontalMirrorRotate90 = 0x00000020u,
    HorizontalMirrorRotate180 = 0x00000040u,
    HorizontalMirrorRotate270 = 0x00000080u,
};

struct PreRotationMatrix {
    // rx = m00 * nx + m01 * ny
    // ry = m10 * nx + m11 * ny
    float m00{1.0f};
    float m01{0.0f};
    float m10{0.0f};
    float m11{1.0f};
    bool valid{true};
    bool swaps_axes{false};
};

inline constexpr PreRotationMatrix preRotationFor(SurfaceTransform t) noexcept {
    switch (t) {
        case SurfaceTransform::Identity:
            return {1.0f, 0.0f, 0.0f, 1.0f, true, false};
        case SurfaceTransform::Rotate90:
            return {0.0f, -1.0f, 1.0f, 0.0f, true, true};
        case SurfaceTransform::Rotate180:
            return {-1.0f, 0.0f, 0.0f, -1.0f, true, false};
        case SurfaceTransform::Rotate270:
            return {0.0f, 1.0f, -1.0f, 0.0f, true, true};
        case SurfaceTransform::HorizontalMirror:
            return {-1.0f, 0.0f, 0.0f, 1.0f, true, false};
        case SurfaceTransform::HorizontalMirrorRotate90:
            return {0.0f, -1.0f, -1.0f, 0.0f, true, true};
        case SurfaceTransform::HorizontalMirrorRotate180:
            return {1.0f, 0.0f, 0.0f, -1.0f, true, false};
        case SurfaceTransform::HorizontalMirrorRotate270:
            return {0.0f, 1.0f, 1.0f, 0.0f, true, true};
    }
    return {1.0f, 0.0f, 0.0f, 1.0f, false, false};
}

inline constexpr const char* surfaceTransformName(SurfaceTransform t) noexcept {
    switch (t) {
        case SurfaceTransform::Identity: return "IDENTITY";
        case SurfaceTransform::Rotate90: return "ROTATE_90";
        case SurfaceTransform::Rotate180: return "ROTATE_180";
        case SurfaceTransform::Rotate270: return "ROTATE_270";
        case SurfaceTransform::HorizontalMirror: return "HORIZONTAL_MIRROR";
        case SurfaceTransform::HorizontalMirrorRotate90: return "HORIZONTAL_MIRROR_ROTATE_90";
        case SurfaceTransform::HorizontalMirrorRotate180: return "HORIZONTAL_MIRROR_ROTATE_180";
        case SurfaceTransform::HorizontalMirrorRotate270: return "HORIZONTAL_MIRROR_ROTATE_270";
    }
    return "UNSUPPORTED";
}

struct Vec2 {
    float x{0.0f};
    float y{0.0f};
};

struct TileCoord {
    int32_t x{0};
    int32_t y{0};
};

inline constexpr Vec2 applyPreRotation(const PreRotationMatrix& m, float nx, float ny) noexcept {
    return Vec2{m.m00 * nx + m.m01 * ny, m.m10 * nx + m.m11 * ny};
}

// Inverse rotation from compositor swapchain NDC back to upright View NDC.
inline constexpr Vec2 applyInversePreRotation(const PreRotationMatrix& m, float rx, float ry) noexcept {
    // Orthogonal matrix (det = +1 or -1): inverse equals transpose!
    return Vec2{m.m00 * rx + m.m10 * ry, m.m01 * rx + m.m11 * ry};
}

inline constexpr Vec2 worldToView(
    float wx,
    float wy,
    float cam_x,
    float cam_y,
    float unit,
    float view_w,
    float view_h) noexcept {
    return Vec2{
        view_w * 0.5f + (wx - cam_x) * unit,
        view_h * 0.5f + (wy - cam_y) * unit,
    };
}

// Deterministic tie-breaking via floor(): [tile, tile + 1) maps back to `tile`.
inline TileCoord viewToWorldTile(
    float vx,
    float vy,
    float cam_x,
    float cam_y,
    float unit,
    float view_w,
    float view_h) noexcept {
    const float wx = cam_x + (vx - view_w * 0.5f) / unit;
    const float wy = cam_y + (vy - view_h * 0.5f) / unit;
    return TileCoord{
        static_cast<int32_t>(std::floor(wx)),
        static_cast<int32_t>(std::floor(wy)),
    };
}

inline constexpr Vec2 viewToSwapchainPixel(
    float vx,
    float vy,
    float view_w,
    float view_h,
    float sw_w,
    float sw_h,
    SurfaceTransform t) noexcept {
    const float nx = (vx / view_w) * 2.0f - 1.0f;
    const float ny = (vy / view_h) * 2.0f - 1.0f;
    const PreRotationMatrix m = preRotationFor(t);
    const Vec2 r = applyPreRotation(m, nx, ny);
    return Vec2{
        (r.x + 1.0f) * 0.5f * sw_w,
        (r.y + 1.0f) * 0.5f * sw_h,
    };
}

} // namespace eidolith::lumen
