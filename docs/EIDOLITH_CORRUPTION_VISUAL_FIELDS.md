# EIDOLITH Procedural Corruption Visual Fields

The C++17 header `app/src/main/cpp/eidolith_corruption_visual.hpp` is a deterministic, presentation-only overlay sampler for the two CATACLYSM corruption identities. It returns straight-alpha RGBA pixels and offers integer-only source-over composition. It neither changes terrain nor owns world progression, propagation, combat, persistence, or save data.

## Visual identities

- **Nullbloom** uses seed-jittered Voronoi fractures, violet boundary glows, and faceted black-violet crystal growth.
- **The Gilded Rot** uses domain-warped amber filaments, branching mineral veins, and clustered gold spores.
- **Ascension** (post-Sundering visual phase) expands fracture/vein coverage and crystal/spore size for each pattern without changing the world state.
- **None** is fully transparent.

`sample(seed, worldX, worldY, kind, age)` is anchored in signed world-pixel coordinates. The same seed and coordinate always produce the same sample; callers pass translated world origins when rendering chunks to preserve exact continuity at seams. Coordinates are checked using wide intermediate arithmetic, including near signed 32-bit limits.

## Host proof

Build and run deterministic checks:

```sh
c++ -std=c++17 -Wall -Wextra -Werror -pedantic -O2 \
  tests/eidolith_corruption_visual.cpp -o /tmp/eidolith-corruption-test
/tmp/eidolith-corruption-test
```

Render an original four-panel preview (Nullbloom Awakening / Ascension above Gilded Rot Awakening / Ascension):

```sh
c++ -std=c++17 -Wall -Wextra -Werror -pedantic -O2 \
  tools/render_eidolith_corruption_preview.cpp -o /tmp/eidolith-corruption-preview
/tmp/eidolith-corruption-preview /tmp/eidolith-corruption.ppm
```

The preview is a CPU-generated illustration of the native C++ sampler, not a gameplay screenshot, GPU benchmark, or claim of live renderer integration. The EIDOLITH engine-verification workflow compiles and runs both the deterministic regression and preview generator on pull requests.
