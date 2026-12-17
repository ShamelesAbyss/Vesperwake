# Android frame evidence

`tools/analyze_frame_evidence.py` analyzes saved `adb shell dumpsys gfxinfo PACKAGE framestats` output using Python's standard library. It works independently of game code and can be integrated before or after PR65. It reads local traces, optionally writes a new JSON artifact, and never invokes ADB, accesses a network, installs an APK, or opens signing credentials.

The interval is `FrameCompleted - IntendedVsync` for an accepted Android HWUI row. The result describes the recent HWUI frames present in that capture. It is not GPU duration, presentation timing, display FPS, input latency, or an end-to-end game benchmark.

The [worked example](FRAME_EVIDENCE_WORKED_EXAMPLE.md) preserves genuine intermediate emulator captures, including slow intervals and rejected timestamps. It is separate from the synthetic unit fixtures and is not a performance pass.

## Capture a matched scene

Use an authorized test device and an already-installed test build. The commands below are instructions, not measurements performed by this PR. Do not use owner signing keys, production credentials, or a production deployment to run them.

1. Record the build commit, APK SHA-256, build variant and package. Record the device model, Android build fingerprint, display refresh configuration, resolution, orientation and fold/layout state. Keep the same device and configuration across builds. Record thermal state, battery/charging state and background activity as capture context.
2. Define a repeatable scene: world/save identifier and seed, camera position, route, input sequence, scene duration and warm-up procedure. Keep the save, seed and input sequence fixed. Run enough warm-up to exclude the setup phase from the intended scene.
3. Reset the package's prior graphics statistics immediately before the scene. Execute the defined scene, then dump the recent statistics immediately. Keep the original unedited text as a CI artifact. The graphics history is bounded and version-dependent; a dump after a long run is not a trace of that entire run.
4. Repeat independent matched captures for each build. Save each repetition separately. Do not concatenate repetitions, different process launches or scenes and call them one continuous run. Inspect the window names, sample count and rejection counts before comparing.

Example shell commands, with real values supplied by the operator:

```sh
SERIAL='YOUR_AUTHORIZED_TEST_DEVICE_SERIAL'
PKG='com.shamelessabyss.vesperwake'
EVIDENCE='/home/ubuntu/prisma-evidence'
mkdir -p "$EVIDENCE"

adb -s "$SERIAL" shell getprop ro.product.model
adb -s "$SERIAL" shell getprop ro.build.fingerprint
adb -s "$SERIAL" shell dumpsys gfxinfo "$PKG" reset
# Now run the predetermined, warmed-up scene and input sequence.
adb -s "$SERIAL" shell dumpsys gfxinfo "$PKG" framestats \
  > "$EVIDENCE/before-framestats.txt"
```

After an independently authorized build change, restore the same starting scene and repeat the procedure into `after-framestats.txt`. Capture commands must succeed; a shell error or an empty graphics history is not evidence of fast frames. `gfxinfo` covers HWUI activity. A renderer or surface that is absent from these statistics needs an appropriate separate profiling source.

Android's official [dumpsys UI-performance documentation](https://developer.android.com/tools/dumpsys#gfxinfo) documents the `gfxinfo PACKAGE framestats` command and describes the output as recent frame timing information. The statistical choices and validation policy below belong to this analyzer, not to Android's own summary percentiles or jank classifier.

## Analyze a raw CI artifact

Run from the repository root with Python 3.8 or newer. No dependency installation is needed. Replace example names and metadata with the actual raw artifact and capture details; these files are not supplied measurements.

```sh
python3 tools/analyze_frame_evidence.py \
  /home/ubuntu/prisma-evidence/before-framestats.txt \
  --label 'baseline COMMIT capture 1' \
  --scene 'actual seed, route and input sequence' \
  --device 'actual device model and Android fingerprint' \
  --layout 'actual fold state, orientation, resolution and refresh setting' \
  --budget-hz 60 \
  --json /home/ubuntu/prisma-evidence/before-frame-analysis.json
```

The console gives accepted sample count, empirical percentiles in milliseconds, the slow-frame count/fraction and exclusion/duplicate/filter counts. JSON includes only the input basename, raw-file SHA-256, metadata, per-window statistics, every rejection count, parser structural issues, warnings and method definitions. Local absolute paths are not serialized. Use distinct capture labels containing source commit and APK SHA-256 to distinguish same-named artifacts. Use `--json -` for JSON-only stdout. A named JSON output is created exclusively; an existing file or symlink is rejected instead of overwritten. Its parent directory must already exist.

When there is more than one window, inspect `windows` in JSON and select the exact string after `Window:` with `--window 'EXACT WINDOW NAME'`. The same selector applies to both files during comparison. Without a selector, accepted intervals from all identified windows are pooled, with a warning for multiple identities. That pool is a distribution of captured window intervals, not an application-wide frame rate.

## Compare two captures

The positional trace is **before**; `--compare` is **after**. Supply explicit, distinct labels and explicit scene/device/layout metadata for each trace. A metadata mismatch is reported, not silently treated as a controlled comparison.

```sh
python3 tools/analyze_frame_evidence.py \
  /home/ubuntu/prisma-evidence/before-framestats.txt \
  --compare /home/ubuntu/prisma-evidence/after-framestats.txt \
  --label 'baseline COMMIT capture 1' \
  --scene 'actual fixed scene' \
  --device 'actual model and Android fingerprint' \
  --layout 'actual fixed display and fold configuration' \
  --compare-label 'candidate COMMIT capture 1' \
  --compare-scene 'actual fixed scene' \
  --compare-device 'actual model and Android fingerprint' \
  --compare-layout 'actual fixed display and fold configuration' \
  --budget-hz 60 \
  --json /home/ubuntu/prisma-evidence/paired-frame-analysis.json
```

Deltas are `after - before`: milliseconds for p50/p95/p99, and fraction units for slow-frame fraction. A fraction delta of `-0.05` means five percentage points lower, not five percent lower. Deltas are descriptive only. The CLI performs no significance test, regression gate or causal attribution, and matching metadata is an operator declaration rather than verification of the experiment. Differences in sample count, selected windows, excluded rows, thermal state or capture history can change the distribution.

Exit codes are `0` when every input has at least one accepted selected interval, `1` when any input has none, and `2` for an invalid invocation or an input/output error. Exit code `0` is not a performance pass. Empty captures still produce a report with zero sample count and **null** percentile, slow count, slow fraction and FPS values. Comparisons involving missing timing values have null deltas. The analyzer never substitutes a fake zero-millisecond result.

## Row validation and duplication

Only nonblank lines inside paired `---PROFILEDATA---` sections are considered. Summary text and numeric data outside those sections are ignored. A complete section has an opening and closing marker. An unterminated final section retains complete valid rows and records a structural issue. Input is UTF-8 (an initial BOM is accepted).

Columns are located by the exact names `Flags`, `IntendedVsync` and `FrameCompleted`, not fixed offsets. Additional columns and reordered legacy/modern headers are supported. One terminal CSV comma and surrounding whitespace are accepted. Repeated valid headers update the mapping. Missing required names or duplicate column names invalidate a header; subsequent rows cannot reuse the previous mapping.

A candidate row must match its header's column count, and all cells must be decimal integers. `NaN`, infinity, scientific notation, fractional timestamps, empty cells and broken CSV are rejected. Unused columns are validated as integers but are not used for timing; a sentinel in an unused GPU column does not alter the completion interval. Required timestamps remain integers until their difference is taken, preserving nanosecond differences even above floating-point integer precision.

Accepted rows have `Flags == 0`. Both required timestamps must be positive and below signed 64-bit `LONG_MAX` (`9223372036854775807`), and completion must be strictly later than intended vsync. Zero, negative, pending/sentinel, equal and backwards completions are excluded. No duration cap removes otherwise valid slow outliers.

Each candidate has exactly one outcome. Errors are classified in this order: malformed CSV; missing valid header; wrong column count; non-integer value; flagged row; sentinel/out-of-range timestamp; non-positive timestamp; completion not after intended vsync. Valid rows are then classified as duplicate, window-filtered or accepted. Thus:

```text
candidate_rows = accepted_rows + excluded_row_count
               + duplicate_rows + skipped_window_rows
excluded_row_count = sum(excluded_rows.values())
```

Invalid headers and structural issues have separate counts; they are not candidate data rows. Rejection counts include all windows, even with `--window`, so malformed data is not hidden by filtering.

Deduplication retains the first valid `(window identity, IntendedVsync, FrameCompleted)` pair across sections of the same named window. Other columns do not create another sample for the same interval. A rejected or pending row does not prevent a later valid completion from being accepted. Identical timing pairs in distinct named windows are retained because they can be separate renderers; `cross_window_same_timing_rows` exposes this overlap. Each unnamed section has its own identity, with a warning, since the originating window cannot be established. Repeated rows within an unnamed section are still deduplicated. Choose a single known render window instead of relying on pooled duplicate heuristics.

## Statistical definitions and scope

For `n` accepted intervals sorted in ascending order, the empirical p-th percentile is the observed value at the one-indexed rank `ceil(p * n)`. The CLI uses p = 0.50, 0.95 and 0.99, without interpolation. For four intervals p50 is the second sorted sample; p95/p99 are the fourth. Small samples therefore have coarse tail percentiles. The analyzer reports sample size and never implies a population percentile or confidence interval.

The default configurable budget is `1000 / 60` milliseconds. A frame is classified slow only when its completion interval is **strictly greater** than that budget. Slow fraction is slow count divided by accepted sample count. This is an analytical threshold, not Android's official jank count, a dropped-frame count or a measurement of the device's actual refresh rate. Adaptive-refresh devices can vary their real budget during a scene.

`one_percent_low_fps` is deliberately **null**, with the reason in `methods`. A reciprocal of a tail completion interval, including `1000 / p99_ms`, is not a defensible measure of presented 1% low FPS: these overlapping work intervals do not provide a complete presented-frame sequence. This tool also does not derive average FPS from sample count or timestamp span.

The timestamps alone provide no startup, memory, audio latency, draw-call count, GPU-duration or presentation measurements. Collect those separately with suitable instrumentation. Real-device qualification requires the raw captures and controlled context; the test fixtures in this PR establish parser and math behavior only.

## Run the synthetic tests

```sh
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover \
  -s tools -p 'test_analyze_frame_evidence.py' -v
```

Every fixture is explicitly **TEST DATA**, not an observed performance result. Tests cover header variants and reordering, malformed rows and columns, finite/integer validation, nanosecond precision, flags, pending sentinels, duplicate windows, exact window selection, partial sections, nearest-rank percentiles, strict budget boundaries, empty/null results, comparison metadata/deltas, CLI exit codes and protection against output overwrites. No game build, Gradle task, device or production credential is required.
