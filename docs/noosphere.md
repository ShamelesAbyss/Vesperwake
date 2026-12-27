# NOOSPHERE in Vesperwake

[Release and SDK](https://github.com/ShamelesAbyss/EIDOLITH/releases/tag/v0.5.0) · [qualified tree](https://github.com/ShamelesAbyss/EIDOLITH/tree/8be5e885e94770352b965be508c9e097e6425de0) · [migration instructions](https://github.com/ShamelesAbyss/EIDOLITH/blob/8be5e885e94770352b965be508c9e097e6425de0/docs/noosphere/NOOSPHERE-COMPATIBILITY-AND-MIGRATION.md) · [upstream measurements](https://github.com/ShamelesAbyss/EIDOLITH/blob/8be5e885e94770352b965be508c9e097e6425de0/docs/noosphere/NOOSPHERE-BENCHMARKS.md)

## Source and binary boundary

The previous 9bd6d176 revision is an ancestor. The 60 previously imported files survived the move with unchanged content under the existing import rules. The game takes the 2D source subset from the qualified tree. Run `python tools/worldforge_pin.py` to verify the 75-file manifest. The one additional worker cleanup adaptation can be regenerated from the upstream tree. `python tools/check_hyperion_cleanup.py` injects worker startup failure and checks termination. No change to upstream is required.

We checked the published checksums of the Android and Windows SDKs, docs and benchmark pack. Android ARM64 archive SHA-256 is `3e04f6af86497d8aba65df12a48c8a59fcdd196e0eb2c1fb4973bafd4d649a66`. Its static library exports the 13 NOOSPHERE controls and nine LEVIATHAN symbols. The two new C/C++ headers extend the existing ABI. The SDK archive omits the game's native entry points and experimental 3D. The game still builds the Rust adapter from source, links its own JNI and renders through native Vulkan.

The example SDK controller creates a separate scheduler and a small 4→8→4 controller. The example checkpoint path restores shard zero with empty brain/genome sections. It cannot replace a game slot. The game retains VPC1, ELT1, the existing living terrain, Hero binding and inventory. No ENCP sidecar, extra simulation thread for wildlife, or duplicated water solver.

## Compatibility before activation

At `5ff250e0`, the foundation alone passed 527 tests, nine extended checks including Titanic, 18 native boundary checks and strict Clippy with scoped upstream style allowances. A cross-build run generated 92 game saves after 181 ticks each on the last 0.4.0 Forge tree. The 0.5.0 reader matched their bytes and geography. Coverage includes Classic, earlier Continental generations and all nine Forge styles across seven sizes. These are host fixtures. The signed Android upgrade is a separate check against the last public APK.

## What runs in Starweave

**HYPERION** handles uncached natural terrain in large, deep views of River and later terrain. The first view stays serial. A spare WorldLane pulse (RRT1 page 97) may start a pool of two workers on systems reporting four or more processors. At most two jobs cover a 96 × 96 view with at least 1,536 uncached deep cells. Normal narrow pans keep the existing cache. The original game thread owns journal edits, light, fluids and final publication. A failed startup or batch falls back to local sampling. Pausing or closing the world leaves no queue of future terrain.

**BIOSPHERE II** samples a 13-tile strip every 30 ticks in eligible Unified surface play. The side-view adapter uses one reusable scratch chunk to test vegetation under local water, daylight and shelter conditions. This bounds the growth pass to 41 dirty cells plus at most 13 from earlier growth. A banner deer may stop on fresh growth, and a new planting in favorable soil matures in three quarters of its usual time. The original cut stump deadline stays intact. No broad migration model or changes to fluid and granular conservation are included.

**SYNAPSE** records a sampled step every 30 ticks and keeps at most 32 readings. In an expedition, open Pack → Field report to see wildlife, weather, available soil readings, local and parallel terrain work and the latest and peak sampled step time. The page is read-only, session-bound and clears at reopen. Step duration excludes rendering, sound submission and end-to-end frame latency. The peak is over the sampled session. Terrain counts measure actual viewport work. A zero parallel count is normal on small views and on a warm cache.

**CORTEX, HEREDITAS and MNEMOSYNE** run in a test-only observer in this release. The test uses genome expression, GEN1 round trips, retained personal observations, a feeding decision and sampled diagnostics on eight wildlife routes. Over 7,680 ticks the two runs matched game state at 64 save checkpoints and eight reopen pairs. The observer matched all 367 reachable food headings. Its score across all movement decisions was 407 of 992. Feeding is only one component of movement. It cannot yet take over general steering, combat or companion behavior. There are no new inherited player stats, learned boss moves or persistent neural weights in these APKs.

## Performance evidence

The [published engine benchmarks](https://github.com/ShamelesAbyss/EIDOLITH/blob/8be5e885e94770352b965be508c9e097e6425de0/docs/noosphere/NOOSPHERE-BENCHMARKS.md) use desktop fixtures. We used these limits in selecting what to activate.

| Fixture | Evidence and implication |
| --- | --- |
| N01 · CORTEX | Feed-forward 100 × 32 median 156 µs. Recurrent 20,000-agent median 39.444 ms. Restrict inference to a measured decision. |
| N02 · HYPERION | The 4.4× comparison uses 16,384 items and eight workers versus spawning threads. Measure against Vesperwake’s scalar cache at phone-sized dimensions. |
| N03 · HEREDITAS | The 32-member, 24-generation fitness result is a synthetic selection task. It gives no assurance of playable lineage balance. |
| N04 · MNEMOSYNE | Median 7.193 ms for serializing 10,000 single-record agents. Avoid population saves on a game pulse. Exercise restoration and content explicitly. |
| N05 · BIOSPHERE II | The 4,096² fixture uses 512 resident cells and a different topology. Keep a local side-view budget. |
| N06 · SYNAPSE | Reported telemetry overhead is 4.7%. Full inspection may copy a brain. Only request a small page and sample actual game ticks. |
| N07 and N08 | The stress and 600-second soak cover engine fixtures. Neither measures a physical Fold switching displays or thermal throttling. |

### Game measurements on a Windows host

| Work | Previous path | New path |
| --- | ---: | ---: |
| Cold 40 × 40 cave, median / p95 | 1346 / 1456 µs | 810 / 1061 µs |
| Cold 60 × 62 cave | 3075 / 3364 µs | 1728 / 2050 µs |
| Cold 78 × 62 surface | 1922 / 2334 µs | 1203 / 1720 µs |
| Tiny 142, median of six run averages | 3.075 µs/tick | 3.448 µs/tick with pasture |
| Thirtieth tick, median / p95 | 8.4 / 9.8 µs | 19.5 / 22.2 µs with pasture |
| Wildlife replay p95 | 20.5 µs | 22.3 µs with the observer |

The terrain fixture checked 1,000 rasters. Cold worker creation can take over 8 ms under contention and is excluded from the steady comparisons. For a gameplay route, start Tiny Continental 101, zoom out to 0.78, mine twelve blocks directly down with a clear return path, change zoom to 0.80 and open the report. The host Fold-sized test used a 1,482 × 1,536 viewport at density 2, measured two serial rebuilds, one pooled rebuild and twelve serial pans, and checked both planes against the scalar cache. Scheduling opportunity, processor budget and camera position matter. The pasture fixture alternated six pairs of 3,600 ticks after 60 warmup ticks. Host timings do not establish sustained frame rate, memory pressure, device audio, battery cost or thermal behavior on a Pixel 10 Pro Fold.

## After Starweave

The test-only observer described above remains a comparison tool. These later decisions are live in the Rust game. All paths use the existing Vesperwake adapter. The same Vulkan scene displays their results.

| Subsystem | Active behavior | Boundaries |
| --- | --- | --- |
| HYPERION | Two-worker cold strip generation. Rainward also skips untouched columns in the existing terrain journal during composition. | Journal composition remains serial. Narrow pans use the local cache. |
| BIOSPHERE II | Grazing, planting deadlines, wheel-fed root beds, Watersign channels fed from the live catchment and Rainward owl flights to measured fresh growth. | A 13-column projection plus up to four wheel beds. Existing catchments own flowing water. The survey never creates extra liquid. |
| CORTEX | Drystone uses one bounded 4 → 3 → 3 evaluator to score visible forage for eligible daytime grazers. | The 7-route comparison measured p95 22.4 → 22.8 µs. Aiming and boss flanks use deterministic rules. No widespread neural inference or training. |
| HEREDITAS | Founder drive by habitat and home, then an inherited juvenile trait from two suitable grazers after a deliberate moss offering. | One family in a Unified world. No global generational evolution. |
| MNEMOSYNE | A Cloudpine owl recalls eligible stumps. Two quiet visits to a young grazer restore a relationship and unlock leading to food. | Countermark also uses two temporary associations to read alternating lateral escapes in two hunts. The optional BRD1 family and BND1 visit records require Seedkin and Pathlight respectively. |
| SYNAPSE | Sampled Rust step cost and terrain activity in the Field report, alongside forage scores, current flight and display callbacks. | A flight is read on demand from the resident animal. Callback timing is Android instrumentation. Neither measures end-to-end presentation. |

### Rainward on the host

The journal benchmark in `river_view::pan_routes` used eight alternating runs per build and 1,536 measured pans per case. All 12 raster fingerprints matched. With 1,024 edits and a 52 × 54 view, the median fell from 16.25 to 11.00 µs for terrain alone and from 63.8 to 57.9 µs with lighting. For 78 × 62 the corresponding medians were 26.45 to 18.4 and 119.45 to 109.15 µs. The 52 × 54 no-edit terrain median was unchanged at 10.8 µs. The 4,096-edit lit view without spare work had a p99 increase from 317.05 to 328.15 µs. This measures composition and view assembly, separate from worker dispatch.

With crossings disabled and enabled over 12,960 simulation ticks per mode, the host p95 stayed at 25 µs. Wildlife-bearing ticks changed from 7.6 to 9.0 µs at the median and 38.6 to 38.8 µs at p95. Reading an active flight cost 3.5 µs at p95. Neither fixture establishes a physical phone frame rate.

### Watersign on hosted Android

The [signed upgrade](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/52045692588) returned to Lark on Android 14. The [recent window](https://github.com/ShamelesAbyss/Vesperwake/releases/download/v0.0.24/v24-pacing.png) at 1080 × 2264 and 60 Hz showed a 16 ms median and 33 ms p95 for 240 callback intervals. One optional terrain survey stayed within budget. One terrain rebuild ran locally. None ran in parallel in this view.

The [expanded report](https://github.com/ShamelesAbyss/Vesperwake/releases/download/v0.0.24/v24-detail.png) recorded 1,314 active intervals. Of those, 27 exceeded 50 ms and the longest measured 216 ms. The Vulkan counter was unchanged on 1,197 intervals. The paused heap reading was 5 MiB managed and 39 MiB native. These counters do not establish frame delivery, dropped frames, GPU usage or thermal stability on hardware. The [two-screen route](fold-validation.md) keeps those checks separate.
