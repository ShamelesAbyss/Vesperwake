# Cave pixels: a native evidence gate

This test uses the existing Lanternfen background painter and the actual
running Canvas composition. It does not modify the live game's art,
visibility, benchmark settings, or lighting policy.

A disposable instrumented app loads a specifically authored pose in the
real seed-0 terrain at (13.5, 28.28). Inventory, terrain, and ore are not
edited. The test first confirms the exact state consumed by the renderer:
two AIR samples in different strata, both unlit, and an AIR sample in the
lower band receiving level 2 from the player's light. It then reads the
corresponding interior color pixels in UiAutomation's actual screenshot.
A generated illustration, a detached bitmap, or a guessed gradient cannot
satisfy the running app assertion.

The old prototype in #55 expected natural ore to act as a light source.
Current rendering treats natural Lumen as non-emitting, so the old bright
coordinate must stay dark. The new lit sample is deliberately weaker and
comes from the ordinary player source. This is an authored test pose, not
a recorded player exploration route or physical-display benchmark.

A separate offscreen Android Canvas check uses generated elevation to test
the two bands and the quieter Bedline: no stroke at 12px per tile, a
stationary interior stroke at 24 and 48px per tile, and unmodified band
centers. Its bitmaps are never exported as gameplay evidence.

Run the opt-in cave proof with matching debug and instrumentation APKs on a
clean, explicitly authorized QEMU emulator. The harness refuses to run on
a physical or ambiguously selected device and does not reset owner data.
API 35 Kotlin source compilation alone does not run this gate.
