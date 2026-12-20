// SPDX-License-Identifier: Apache-2.0
#include "eidolith_lumen_transform.hpp"

#include <cassert>
#include <cmath>
#include <cstdio>

using eidolith::lumen::PreRotationMatrix;
using eidolith::lumen::SurfaceTransform;
using eidolith::lumen::TileCoord;
using eidolith::lumen::Vec2;
using eidolith::lumen::applyInversePreRotation;
using eidolith::lumen::applyPreRotation;
using eidolith::lumen::preRotationFor;
using eidolith::lumen::viewToSwapchainPixel;
using eidolith::lumen::viewToWorldTile;
using eidolith::lumen::worldToView;

static bool approxEq(float a, float b, float eps = 1e-3f) {
    return std::fabs(a - b) <= eps;
}

int main() {
    // 1. All 8 VkSurfaceTransformFlagBitsKHR values are valid orthogonal matrices.
    const SurfaceTransform all_transforms[] = {
        SurfaceTransform::Identity,
        SurfaceTransform::Rotate90,
        SurfaceTransform::Rotate180,
        SurfaceTransform::Rotate270,
        SurfaceTransform::HorizontalMirror,
        SurfaceTransform::HorizontalMirrorRotate90,
        SurfaceTransform::HorizontalMirrorRotate180,
        SurfaceTransform::HorizontalMirrorRotate270,
    };
    for (SurfaceTransform t : all_transforms) {
        const PreRotationMatrix m = preRotationFor(t);
        assert(m.valid);
        const Vec2 sample{-0.37f, 0.62f};
        const Vec2 rot = applyPreRotation(m, sample.x, sample.y);
        const Vec2 back = applyInversePreRotation(m, rot.x, rot.y);
        assert(approxEq(back.x, sample.x, 1e-5f));
        assert(approxEq(back.y, sample.y, 1e-5f));
    }

    // 2. Reproduce f232056 bug on non-square asymmetric Fold surface (2076 x 1885, Rotate90):
    //    On f232056, vkCmdBlitImage assumed Identity even when caps.currentTransform == Rotate90,
    //    causing a horizontal moss floor (constant vy, varying vx) to become vertical on display.
    {
        const float view_w = 1885.0f;
        const float view_h = 2076.0f;
        const float sw_w = 2076.0f;
        const float sw_h = 1885.0f;
        const float cam_x = -4.25f;
        const float cam_y = 9.75f;
        const float unit = 47.5f;

        // Asymmetric horizontal moss floor at wy = 10 from wx = -12 to wx = +10.
        const Vec2 left_view = worldToView(-12.0f, 10.0f, cam_x, cam_y, unit, view_w, view_h);
        const Vec2 right_view = worldToView(10.0f, 10.0f, cam_x, cam_y, unit, view_w, view_h);
        assert(approxEq(left_view.y, right_view.y));
        assert(right_view.x > left_view.x);

        // Broken f232056 identity mapping puts both points on the SAME swapchain y (so after
        // the compositor rotates 90 deg, the floor turns VERTICAL — exact user Fold screenshot!).
        const Vec2 broken_l = viewToSwapchainPixel(left_view.x, left_view.y, view_w, view_h, sw_w, sw_h, SurfaceTransform::Identity);
        const Vec2 broken_r = viewToSwapchainPixel(right_view.x, right_view.y, view_w, view_h, sw_w, sw_h, SurfaceTransform::Identity);
        assert(approxEq(broken_l.y, broken_r.y)); // Horizontal in unrotated buffer == vertical after compositor Rotate90!

        // Fixed Rotate90 pre-rotation swaps axes in swapchain buffer so compositor outputs UPRIGHT horizontal floor!
        const PreRotationMatrix m90 = preRotationFor(SurfaceTransform::Rotate90);
        assert(m90.swaps_axes);
        const Vec2 fixed_l = viewToSwapchainPixel(left_view.x, left_view.y, view_w, view_h, sw_w, sw_h, SurfaceTransform::Rotate90);
        const Vec2 fixed_r = viewToSwapchainPixel(right_view.x, right_view.y, view_w, view_h, sw_w, sw_h, SurfaceTransform::Rotate90);
        assert(approxEq(fixed_l.x, fixed_r.x, 0.5f)); // Same swapchain X -> SAME display Y after Rotate90!
        assert(std::fabs(fixed_r.y - fixed_l.y) > 500.0f);

        // Verify ALL 4 corners and asymmetric landmarks map back to upright view within <= 1 physical pixel.
        const Vec2 anchors[] = {
            worldToView(-12.0f, 2.0f, cam_x, cam_y, unit, view_w, view_h),   // top-left raised block
            worldToView(10.0f, 12.0f, cam_x, cam_y, unit, view_w, view_h),   // right wall
            worldToView(-3.0f, 8.0f, cam_x, cam_y, unit, view_w, view_h),    // placed lamp
            worldToView(-4.0f, 10.0f, cam_x, cam_y, unit, view_w, view_h),   // Surveyor feet
            worldToView(2.0f, 10.0f, cam_x, cam_y, unit, view_w, view_h),    // plant root
            worldToView(5.0f, 10.0f, cam_x, cam_y, unit, view_w, view_h),    // creature feet
        };
        for (const Vec2& a : anchors) {
            const Vec2 sp = viewToSwapchainPixel(a.x, a.y, view_w, view_h, sw_w, sw_h, SurfaceTransform::Rotate90);
            const float rnx = (sp.x / sw_w) * 2.0f - 1.0f;
            const float rny = (sp.y / sw_h) * 2.0f - 1.0f;
            const Vec2 unrot = applyInversePreRotation(m90, rnx, rny);
            const float vx = (unrot.x + 1.0f) * 0.5f * view_w;
            const float vy = (unrot.y + 1.0f) * 0.5f * view_h;
            assert(std::fabs(vx - a.x) <= 1.0f);
            assert(std::fabs(vy - a.y) <= 1.0f);
        }
    }

    // 3. Forward/inverse tile picking round-trip (negative coords, zoom, non-integer pitch).
    const float pitches[] = {24.0f, 37.35f, 48.0f, 71.9f};
    const float cams[] = {-13.4f, 0.0f, 17.8f};
    for (float unit : pitches) {
        for (float cx : cams) {
            for (int wy = -20; wy <= 20; wy += 5) {
                for (int wx = -20; wx <= 20; wx += 5) {
                    const Vec2 center = worldToView(wx + 0.5f, wy + 0.5f, cx, 6.25f, unit, 1080.0f, 2340.0f);
                    const TileCoord picked = viewToWorldTile(center.x, center.y, cx, 6.25f, unit, 1080.0f, 2340.0f);
                    assert(picked.x == wx && picked.y == wy);
                }
            }
        }
    }

    // 4. Unsupported transform bitfield rejected cleanly.
    assert(!preRotationFor(static_cast<SurfaceTransform>(0x100u)).valid);

    std::puts("EIDOLITH_LUMEN_TRANSFORM_PASS");
    return 0;
}
