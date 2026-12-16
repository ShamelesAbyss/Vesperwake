# Survey Table preview renderer

The layout accepts 48 or 96 actual columns, ordered by endpoints first and then breadth-first gap refinement. Sampling is read-only inside the selected footprint; a partial frame explicitly retains gaps. It does not interpolate height or signal between missing columns. A sampled signal of zero is distinct from an unavailable or not-yet-sampled measurement. Current shallow and deep layers reflect two independently sampled depths, not a UI axis representing physical depth.

The native Canvas helper uses retained geometry for terrain, belt silhouettes, and separate crust and damping strips. It draws no more than nine draw calls and avoids rebuilding paths when the immutable snapshot and bounds are unchanged. Too little room for a legible sample strip returns without drawing; the future surrounding screen will own the accessible labels and textual fallback.

Actual host tests verified 864 columns across all six footprints, exact signed positions, progressive filling, true shallow/deep values, and no confusion between missing and measured-zero values. The Canvas helper and optional sparse-vs-full offscreen test compiled against Android API 35. The Android proof has not executed and is not an emulator screenshot, user interface integration or hardware measurement. No gameplay or save changes.
