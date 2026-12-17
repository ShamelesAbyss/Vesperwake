# PRISMA player flight sprites

## Base and scope

This focused milestone starts from published #71, `248e0e7b56da55427f6a64ae03cf76ce04181e64`, on `manus/prisma-flight-sprites`. Actual gameplay now selects rising and falling Surveyor sprites from completed world displacement. Ground contact starts a six-tick, one-shot landing recovery.

`SurveyorFlight` is worker-owned beside `SurveyorStride`. It retains one world reference and scalar observations, with no per-tick allocation or growing cache. It reads completed y displacement and `groundedLastTick`; it neither predicts physics nor writes worlds or saves. Repeated ticks do not advance recovery. World replacement, tick gaps, rewind and `clearFieldMotion` discard the prior phase. The first sample establishes a baseline rather than inventing a landing.

Actual collision settling can briefly release the contact flag after first impact. The bounded landing phase continues across that settling tick only while actual contact or the existing authoritative `isGrounded` query confirms support. Upward displacement and lost support cancel recovery immediately. `Frame` publishes only the immutable pose enum and landing age to `FieldArt`.

Mining retains priority. Unknown flight observations retain generic AIR. Legacy enabled idle, walk, generic air and mining timings are unchanged. The existing #71 animation-admission gate still controls cycling. Without admission, every actual pose uses its first frame, including landing at every recovery age. LAND uses its bounded age, never global tick modulo.

## Original source art

`tools/generate_prisma_atlas.py` remains the sole original artwork source. It appends two rise, two fall and two landing frames after the original eighteen. The new poses reuse the Surveyor's ivory hood, amber visor, mauve coat, brass fittings, sample pack and lantern palette. There are no downloaded, proprietary or paid generated assets.

The actor atlas is now 324 × 156 pixels. Frames remain 32 × 48 with anchor `(16,24)`, two-pixel edge/corner extrusion and point filtering. Physics bounds are unchanged. Registry counts and dimensions derive from frame layout constants. Generator checks pin the complete legacy two rows, including gutters, to #71's RGBA digest and pin terrain PNG bytes to their original digest.

## Dependencies and rollback

The implementation depends only on the existing #71 PRISMA atlas and motion-admission foundation. Python 3/Pillow and cached Kotlin/Gradle are existing build tools; no new dependency was installed. It is independent of the parallel landing-audio work. Revert this focused patch to restore the eighteen-frame atlas and selector, with no save migration. Package, workflow, signing and release settings are untouched.

## Checks and limits

The flight checks run from `PrismaAtlasChecks` through the existing `checkSandbox` gate. They cover a real seed-six walk/jump/rise/fall/landing trace, collision settling, exact control-world save parity, same-tick idempotence, context clear, world replacement, tick gaps, rewind and signed tick extremes. They also cover support removal and jump cancellation during recovery, static actual poses, mining priority, valid atlas bounds, the original eighteen metadata regions and independently calculated legacy timing.

Local qualification uses an isolated core-only Gradle harness, the existing Python suite, generator `--check`, and `git diff --check`. The adapted source harness requires the compiled `SurveyorFlight.class` before compiling actual app and instrumentation Kotlin sources against cached API-35-compatible classes. It uses generated `R`/`BuildConfig` stubs. Source compilation is not APK assembly or native instrumentation execution.

Logs and a nearest-neighbor sprite-only preview are stored outside the repository under `/home/ubuntu/prisma-evidence/prisma-flight-*`. The preview is not a gameplay screenshot. No ADB, emulator, physical-device or new native rendering proof is included.
