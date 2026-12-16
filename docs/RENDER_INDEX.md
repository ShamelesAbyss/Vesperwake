# Cached render indexing

Each newly sampled terrain raster now records its existing lumen-cell positions in original paint order and first opaque row per column. Camera frames reuse that immutable index for vein stamps and ray-free rain occlusion. Tiles, animation, camera, weather and simulation are unchanged. 226 synthetic and generated fixtures assert exact position ordering and rain visibility.

One paired Linux amd64 JDK 21.0.13.1 **host sub-workload**, not frame rate: 240 loop iterations, a fresh real terrain raster every eight, and 48 rain queries per iteration; 8 warmup pairs and 21 measured. Digest -5186490185635007600 matched. Whole-loop median 0.867 ms → 0.381 ms, p95 1.000 ms → 0.594 ms. This does not measure display or GPU work. Run `com.shamelessabyss.vesperwake.core.RasterBenchKt` on the compiled core test classpath.

A separate 3×65,536-tick host replay (seeds 8, 9, 237019) compares uninterrupted simulation with eight explicit neutral-input reloads per seed. Action outcomes, position, clock, inventories and whole save bytes agree. Largest sampled save was 1,496 B (158 terrain edits), not a global heap or all-world memory claim. The format separately limits possible saves. Held hardware contacts are deliberately not persisted.
