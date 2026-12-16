# Rain index: correctness and CPU cost

The earlier viewport index could mistake air at the camera crop's top edge
for open sky. The new index uses actual terrain above the crop. This measure
isolates the index. It does not include Canvas, the weather renderer, app
frame pacing, speakers, mobile thermals, or graphics hardware.

## Reproduce

With the pinned Gradle 8.11.1, Java 21 and the configured Android SDK:

```sh
gradle --offline --no-build-cache :core:benchmarkRainSky
```

The fixture is 24 deterministic 78×62 viewports from four seeds and six
crop geometries, with 48 top-band queries per viewport. One world has a roof
built with actually mined stock. The benchmark prepares world/raster data and
checks an independent vertical oracle outside timed samples. In each JVM,
warmup and 51 cold-rebuild or 71 cached-query pairs alternate which path runs
first. The reported difference ranks per-pair deltas; it is not the difference
of the two separately ranked p50 values.

## Host evidence

On an x86-64 EPYC 9V74 host using OpenJDK 21.0.13.1 and Kotlin 2.1.21,
three fresh runs agreed on the exact results. The crop-local baseline allowed
17,875 of 116,064 cells as wet; the sky-aware index allowed 17,429 and removed
**446 false positives**, with no false negatives against the oracle in this
fixture. Stable signed checksums: legacy `-1187627989137929988`, sky-aware
`3815235177572001933`.

The three per-fork p50 added times were **54.58, 48.26 and 40.07 µs per entire
24-viewport cold suite**, and **0.351, 0.259 and 0.436 µs per 1,152-query
cached suite**. A later Gradle-wired run matched the checksums and measured
13.96 µs cold and 0.436 µs cached added per suite. Timing varies with JVM/JIT
and host load; the correct result matters more than any individual timing.
The fix has a measured CPU cost in these runs, not a measured speedup.
No figure is a Pixel, Tensor, Android, GPU, or frame-rate result.

## Regrowth: exact state, less procedural height work

Rain can regrow a dug Moss block only over Earth, without a roof or the player
in the way. In an editable column the first generated layer under Moss is
always Earth and the cells above Moss are always Air. The old check repeatedly
recomputed the same column height through general tile queries. The new check
consults the existing canonical override map for those known layers. With no
edits, nothing has been dug and the check returns immediately. This changes no
weather schedule, terrain format or save field.

The pinned host comparison uses **48 signed seeds in four scenarios**. It
matched player pose, fixed clock and terrain-change epoch at all **368,640 paired
ticks**, and **6,144 encoded save snapshots**. All 41 real regrowths matched.

| Scenario | Original height calculations | Optimized |
| --- | ---: | ---: |
| Pristine | 38,400 | 0 |
| Exposed dig | 43,272 | 16,050 |
| Roofed dig | 40,841 | 38,400 |
| Dug subsoil | 38,400 | 38,400 |
| Total | 160,913 | 92,850 |

That is 42.3% fewer procedural height calculations **inside the regrowth check
for this host suite**. It is not a timing, frame-rate, GPU, battery or device
measurement. The counters are injected into two isolated host copies and are
not part of the game.

### Reproduce offline

First compile the primary Kotlin module and set the pinned Kotlin 2.1.21
`VESPER_KOTLIN_COMPILER_CP` and `VESPER_KOTLIN_STDLIB` variables as in
[the toolchain guide](FIELDWORK_CHECKPOINT.md#repeat-the-source-only-fallback).
The old bytes are pinned to a local Git blob; if it is not in a shallow
checkout, supply an exact copy of that source file from the repository history.

```sh
gradle --offline :core:compileKotlin
base=51749da7bd3da1d03f223af5ebfd2e54fe6b79c4
temp=$(mktemp -d)
git cat-file blob "$base" >"$temp/old.kt"
file=core/src/main/kotlin/com/shamelessabyss/vesperwake/core/Sandbox.kt
tests=core/src/test/kotlin/com/shamelessabyss/vesperwake/core
classes="$PWD/core/build/classes/kotlin/main"
python3 tools/measure_rain_regrowth.py "$temp/old.kt" "$file" "$temp/pair"
java -cp "$VESPER_KOTLIN_COMPILER_CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
  -no-stdlib -no-reflect -jvm-target 17 -Xfriend-paths="$classes" \
  -classpath "$VESPER_KOTLIN_STDLIB:$classes" -d "$temp/pair/run.jar" \
  "$temp/pair/Sandbox.kt" "$temp/pair/RegrowthReference.kt" \
  tests/RainRegrowthComparison.kt "$tests/EnvironmentChecks.kt" "$tests/FenWeatherSeamChecks.kt"
java -cp "$temp/pair/run.jar:$classes:$VESPER_KOTLIN_STDLIB" \
  com.shamelessabyss.vesperwake.core.RainRegrowthComparisonKt
```

## Shelter soundtrack: bounded single-column queries

The shelter soundtrack needs only the player's column. It now checks that
column directly without allocating a BooleanArray. A small edit journal is
still cheap to iterate; with many edits, the query checks only the bounded
vertical sky band, ignoring edits elsewhere. The multi-column weather
renderer keeps the existing viewport mask.

The Kotlin host test matches the existing one-column mask across **17,442**
queries: terrain boundaries, a genuinely mined shaft, an earned and placed
roof, and sparse and saturated terrain journals read through save versions
1–3. Queries don't change world bytes or terrain epoch. A same-seed world
reopened with a different roof must not inherit the shelter cache.

In a separately instrumented worst-case example, 128 open columns with all
8,192 edits elsewhere made the old mask visit 1,048,576 journal entries. The
new query made 12,288 direct key probes, 96 per column. These count different
operations, not elapsed time; an old scan that finds a roof early can already
end quickly. This does not establish Android audio, frame pacing, or physical
hardware performance.
