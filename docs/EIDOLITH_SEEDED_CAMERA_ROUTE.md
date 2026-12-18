# EIDOLITH seeded camera route

The debug-only Strata test adapter generates a disposable Kotlin world and
snapshots one bounded light/material viewport as EDL1. Its fixed proof route
crosses a small natural seam and returns to its first camera position. Generated
Lumen in the route includes cells that must still look like stone. No live
world, save slot, or player state is used.

The route is limited to 64 one-tile steps and a 96×64 snapshot. Each step
identifies a fully contained 4×4 native Strata crop with an independently
derived Kotlin material grid. An Android test can prepare the immutable
frame once with Rust JNI and use the step origins to present each crop. The
adapter itself is not an Android presentation or a frame-rate benchmark.

Host proof (offline, after building the matching core module with Kotlin 2.1.21):

```sh
gradle --offline :core:jar
bash tools/check_eidolith_seeded_route.sh
```

The host proof compiles the real Rust FFI library, feeds it the Kotlin EDL1
packet, and compares all native C++ crops to the Kotlin scalar expectations.
It exercises deterministic reconstruction, bounds, adjacency, route ownership
and concealment. Actual Android Vulkan presentation and pacing remain separate
verification.
