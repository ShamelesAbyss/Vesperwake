# Real emulator capture: intermediate PRISMA reconciliation

The analyzer now has genuine live-process Android input alongside its synthetic unit fixtures. These captures are slow and have rejected timestamps. They demonstrate trace validation and reporting, not a performance improvement or 60-FPS qualification.

## Capture identity

The input comes from [PRISMA run 49980585397](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49980585397), source `3d12e36999a7abdb60ab6ba6ec08bfe99404bb1d`. Its isolated debug APK is 3,200,848 bytes, SHA-256 `fa658618280e29bb3a62aa8ecbddae0e4d14d35bd7e5063590431cb10ae75f97`. Package: `com.shamelessabyss.vesperwake.preview.prisma`.

Both hosted instances identify as `Android SDK built for x86_64`, with fingerprint `Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys`. They use SwiftShader. Compact is 540×1200 at density 210; wide is 1000×820 at density 160. Neither instance is physical Tensor hardware or a hinge test.

The natural seed-8 instrumentation exercised gameplay and settings before taking the raw dump while the process was alive. Statistics were not reset immediately before a fixed benchmark scene. Each dump contains recent bounded HWUI history, including surrounding UI work, rather than a continuous trace of the full playthrough. There is no matched original-build capture.

Ashlan subsequently found an input-consumer bypass, a lost accessibility warning and a dropped stabilized audio admission in this intermediate source. Follow-up corrections are on PR #65. These captures do not qualify those later changes. The analyzer remains independent of that game branch.

## Accepted rows and results

| Capture | Candidates | Accepted | Rejected: completion not after vsync | p50 ms | p95 ms | p99 ms | Above analytical 60-Hz budget |
|---|---:|---:|---:|---:|---:|---:|---:|
| Compact | 120 | 117 | 3 | 175.764 | 306.511 | 342.827 | 117 / 117 |
| Wide | 120 | 116 | 4 | 164.193 | 220.046 | 280.458 | 116 / 116 |

The interval is `FrameCompleted - IntendedVsync`. These are HWUI completion intervals, not GPU duration, presentation timing, display FPS or input latency. All accepted intervals exceed `1000/60` milliseconds. Analyzer exit 0 means valid selected rows exist; it is not a performance pass. `one_percent_low_fps` is null by design. There are no duplicate rows or parser structural errors in these inputs.

Do not compare the two layouts as before/after builds, infer a hardware speedup, or use these short emulated tails to claim sustained frame rate. A controlled comparison needs matched scene/device conditions and independent repeats, as described in [FRAME_EVIDENCE.md](FRAME_EVIDENCE.md).

## Reproduce and inspect

Raw inputs are preserved unedited:

- [Compact raw framestats](evidence/prisma-3d12e36/compact/prisma-live-frame-stats.txt) and [analysis JSON](evidence/prisma-3d12e36/compact/analysis.json).
- [Wide raw framestats](evidence/prisma-3d12e36/wide/prisma-live-frame-stats.txt) and [analysis JSON](evidence/prisma-3d12e36/wide/analysis.json).

Each JSON records the raw input’s SHA-256, basename-only provenance, explicit capture metadata, rejected-row counts and method definitions. The wide output selects its exact render window; the compact capture has one named window. Use the same explicit metadata when reproducing. The JSON output argument must name a new file:

```sh
python3 tools/analyze_frame_evidence.py \
  docs/evidence/prisma-3d12e36/compact/prisma-live-frame-stats.txt \
  --label '3d12e36 APK fa658618280e29bb3a62aa8ecbddae0e4d14d35bd7e5063590431cb10ae75f97' \
  --scene 'Natural seed 8; recent gameplay/settings history; no reset or baseline' \
  --device 'Android SDK x86_64 API35; SwiftShader; fingerprint in capture metadata' \
  --layout 'compact 540x1200 density210; emulator, not physical fold' \
  --budget-hz 60 --json /tmp/prisma-compact-new-analysis.json
```

## Separate observations in the original artifacts

The original run also retained live `meminfo`, an offscreen all-solid Canvas stress test, screen video and host audio PCM. These are different measurement sources and are not inputs to this analyzer. Compact live total PSS was 71,093 KB at one snapshot. The wide stress run capped bitmap builds at two/redraw and tracked resident bytes at 3,538,944. Its wall times measure offscreen software-Canvas CPU work, not display frames.

Both host monitor WAV captures were entirely silent. The wide payload independently contains only zero-valued samples. Stream activity, a passed native smoke check and zero clipping in silent PCM do not establish audible output. Physical route behavior, audio latency, startup, GPU draw calls and sustained thermal performance remain unmeasured here.
