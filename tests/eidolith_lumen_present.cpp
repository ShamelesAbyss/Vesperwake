// SPDX-License-Identifier: Apache-2.0
#include "eidolith_lumen_present.hpp"
#include <cassert>
#include <cstdio>
#include <vector>

struct Sample {
    bool valid;
    uint64_t epoch;
    uint64_t enqueue_ns;
    int view_w, view_h;
    int camera;
    std::vector<int> tiles, lights, trees, ui;
};

int main() {
    using eidolith::lumen::PresentedCosts;
    const PresentedCosts costs{11, 12, 13, 14, 15, 16, 17, 18};
    int64_t slots[10]{};
    slots[0] = slots[9] = -99;
    costs.copy(nullptr, true);
    costs.copy(slots + 1, true);
    for (int i = 1; i <= 8; ++i) assert(slots[i] == i + 10);
    costs.copy(slots + 1, false);
    assert(slots[1] == -1);
    for (int i = 2; i <= 8; ++i) assert(slots[i] == 0);
    assert(slots[0] == -99 && slots[9] == -99);
    using eidolith::lumen::takeNewerFrame;
    Sample current{true, 9, 100, 541, 1199, -3, {-1}, {0}, {1}, {2}};
    for (int n = 1; n <= 4096; ++n) {
        const auto t = current.enqueue_ns;
        Sample fresh{true, 9, t+123, 541, 1199, n, {n, n}, {n+1}, {n+2}, {n+3}};
        auto* before = current.tiles.data();
        auto* next = fresh.tiles.data();
        assert(!takeNewerFrame(current, fresh, 9, true));
        assert(!takeNewerFrame(current, fresh, 10, false));
        fresh.epoch = 10;
        assert(!takeNewerFrame(current, fresh, 9, false));
        fresh.epoch = 9;
        fresh.view_w = 540;
        assert(!takeNewerFrame(current, fresh, 9, false));
        fresh.view_w = 541;
        fresh.enqueue_ns = t-1;
        assert(!takeNewerFrame(current, fresh, 9, false));
        fresh.enqueue_ns = t;
        assert(!takeNewerFrame(current, fresh, 9, false));
        assert(current.tiles.data() == before && fresh.valid && fresh.tiles.data() == next);
        fresh.enqueue_ns = t+123;
        assert(takeNewerFrame(current, fresh, 9, false) == 123);
        assert(current.valid && !fresh.valid);
        assert(current.tiles.data() == next && fresh.tiles.data() == before);
        assert(current.camera == n && current.tiles[1] == n && current.lights[0] == n+1 &&
               current.trees[0] == n+2 && current.ui[0] == n+3);
        fresh.enqueue_ns = t+500;
        assert(!takeNewerFrame(current, fresh, 9, false));
    }
    std::puts("4096 coherent LUMEN frame refreshes and lifecycle controls passed");
}
