// SPDX-License-Identifier: Apache-2.0
// Gate 3 UBSan+ASan stress test: verifies 5,000 cosmetic quads + critical HUD/font quads
// NEVER drop critical quads and accurately report dropped_cosmetic_quads, plus tests
// pure C++17 procedural bitmap font rasterization (`eidolith_lumen_font.hpp`).

#include <cassert>
#include <cstdio>
#include <vector>

#include "eidolith_lumen_budget.hpp"
#include "eidolith_lumen_font.hpp"

int main() {
    using namespace eidolith::lumen;

    // 1. Quad priority budget stress test: 5000 cosmetic + 120 critical = 5120 quads.
    std::vector<int> quads(5120);
    std::vector<uint32_t> flags(5120);
    for (int i = 0; i < 5000; ++i) {
        quads[i] = i;
        flags[i] = 0u; // cosmetic
    }
    for (int i = 5000; i < 5120; ++i) {
        quads[i] = i;
        flags[i] = 3u | kQuadFlagCritical; // critical UI glyph quad
    }
    int emitted_critical = 0;
    int emitted_cosmetic = 0;
    const OverlayBudgetStats st = applyOverlayBudget(
        quads.data(), flags.data(), static_cast<uint32_t>(quads.size()),
        [&](int /*q*/, uint32_t f) {
            if (f == 3u) ++emitted_critical;
            else ++emitted_cosmetic;
        });
    assert(st.cosmetic_accepted == kMaxCosmeticOverlayQuads);
    assert(st.cosmetic_dropped == 5000u - kMaxCosmeticOverlayQuads);
    assert(st.critical_accepted == 120u);
    assert(st.critical_dropped == 0u);
    assert(emitted_cosmetic == static_cast<int>(kMaxCosmeticOverlayQuads));
    assert(emitted_critical == 120);

    // The platform submits signed JNI flags. Reject exactly the excess per
    // class without reordering scene sprites interleaved with HUD and warnings.
    std::vector<int32_t> mixed(6000);
    for (uint32_t i = 0; i < mixed.size(); ++i) {
        mixed[i] = (i % 4 == 0 ? kQuadFlagCritical : 0u) | (i % 5);
    }
    uint32_t emitted = 0, previous = 0;
    const auto stats = forEachAdmittedOverlay(mixed.data(), static_cast<uint32_t>(mixed.size()),
        [&](uint32_t i, uint32_t texture) {
            assert(emitted == 0 || i > previous);
            assert(texture == i % 5);
            assert(i < 4096);
            ++emitted;
            previous = i;
        });
    assert(emitted == 4096 && stats.cosmetic_dropped == 1428 && stats.critical_dropped == 476);
    assert(stats.critical_accepted == 1024 && stats.cosmetic_accepted == 3072);

    // 2. Native procedural font rasterizer verification (zero Android/Skia dependencies).
    const std::vector<uint8_t> rgba = font::rasterizeAtlasRgba();
    assert(rgba.size() == static_cast<size_t>(font::kAtlasSize) * static_cast<size_t>(font::kAtlasSize) * 4u);
    size_t lit_pixels = 0;
    for (size_t i = 3; i < rgba.size(); i += 4) {
        if (rgba[i] == 255u) ++lit_pixels;
    }
    assert(lit_pixels > 1000u);
    // Field marks use the existing lower rows only, never the glyph cells.
    // Verify all sources are painted, distinct and isolated by a clear gutter.
    std::vector<uint32_t> stamps;
    const auto check_stamp = [&](int x,int y,int width,int height) {
        int count = 0;
        uint32_t stamp = 2166136261u;
        for (int j=-1;j<=height;++j) for (int i=-1;i<=width;++i) {
            const auto* pixel = &rgba[static_cast<size_t>(((y+j)*256+x+i)*4)];
            if (j<0 || i<0 || j==height || i==width) assert(pixel[3] == 0);
            else {
                if (pixel[3]) ++count;
                for(int c=0;c<4;++c) stamp=(stamp^pixel[c])*16777619u;
            }
        }
        assert(count>=30);
        for(uint32_t previousStamp : stamps) assert(previousStamp!=stamp);
        stamps.push_back(stamp);
    };
    for(int i=0;i<36;++i) check_stamp(2+(i%12)*20,114+(i/12)*20,16,16);
    for(int i=0;i<8;++i) check_stamp(2+(i%2)*128,177+(i/2)*20,124,18);
    const font::UvRect uvA = font::uvForCodepoint('A');
    const font::UvRect uvArrow = font::uvForCodepoint(0x2192u);
    assert(uvA.u1 > uvA.u0 && uvA.v1 > uvA.v0);
    assert(uvArrow.u1 > uvArrow.u0 && uvArrow.v1 > uvArrow.v0);

    std::printf("EIDOLITH_LUMEN_BUDGET_AND_FONT_PASS cosmetic_dropped=%u critical_kept=%u font_lit_px=%zu\n",
                st.cosmetic_dropped, st.critical_accepted, lit_pixels);
    return 0;
}
