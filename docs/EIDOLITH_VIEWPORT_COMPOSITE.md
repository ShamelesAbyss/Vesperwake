# EIDOLITH viewport compositing conformance

The host-only conformance planner reuses Rust frame chunk intersections from
Visibility, not the streaming cache. It maps every intersecting non-air batch
through a common fixed-point pan and zoom. The unclipped destination keeps the
sampling phase; a separate half-open scissor clips it to the surface. A graphics
backend must apply this scissor without rescaling the source. This check does
not connect the production renderer, bind GPU textures, or change simulation,
saves, or Canvas.

    cargo test --offline --locked --manifest-path engine/eidolith/Cargo.toml --test viewport_composite_conformance

The fixture is a 48×32 EDL1 snapshot at (-36, -8) for seed 0xE1D0117, generated
offline by the real Kotlin Sandbox. It crosses signed 32-tile chunk borders and
includes actual concealed Lumen. Tests compare the composited materials with a
separate direct per-cell projection. They also exercise partially clipped
tiles, fractional zoom, nonoverlap, low-zoom zero-pixel tiles, and signed
coordinate extremes.

To reproduce the source packet with Kotlin 2.1.21 after building :core:jar:

    work=$(mktemp -d)
    adapter=app/src/eidolithStrataLabTest/java/com/shamelessabyss/vesperwake/eidolith/EidolithSeededCameraRoute.kt
    kotlinc "$adapter" tests/EidolithCompositeSeedFixture.kt -classpath core/build/libs/core.jar -include-runtime -d "$work/fixture.jar"
    java -cp "$work/fixture.jar:core/build/libs/core.jar" com.shamelessabyss.vesperwake.eidolith.EidolithCompositeSeedFixtureKt |
      fold -w128 | diff - engine/fixtures/viewport-composite-seeded.hex
    rm -rf "$work"
