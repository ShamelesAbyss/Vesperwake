# Genesis verification ledger

Checkpoint: December 16, 2026, 10:28 a.m. Pacific.
This is a record of a private development branch, not a release announcement.

## Integration and qualification boundary

- GitHub readback: repository **private**; `main` unchanged at
  `07ba8ac29d82adff1b2a9da624eaaa1179876c52`; no GitHub release record.
- Seven intentional drafts remain: #28 (side-by-side preview), #32 and #35
  (optional Vulkan work), #43 (fold setup), #55 (actual capture checks), #61
  (owner signing), and #64 (consolidated game). This checkpoint creates no
  extra pull request, and does not force, merge or delete a branch.
- `genesis/staged-verification` contains newer verified local work, based on
  `8cb1f57f416238abdc3d5d92053dc80d7f87d00a` before this document-only checkpoint.
  No current staging checkpoint inherits a hosted pass from an older commit.
- The previous hosted baseline [49763354405](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49763354405)
  passed on older main. Six workflows for #64's exact
  `41feffc5851e14c63b214f36832d6ba3bec3abb1` reported failure before job
  steps. In [Android foundation](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49850167489)
  and [software Vulkan](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49850167251),
  the needed logs were unavailable. The cause was not established. Neither a
  new deployment nor an unchanged retry is a substitute for qualifying the
  exact intended source.
- The official signing workflow remains separate. Current standard and
  side-by-side builds are developer artifacts. Owner signing and release
  publication were not attempted. Nothing here passed an on-device run of the
  current integrated candidate. No physical Tensor, PowerVR, sound, hinge,
  temperature, battery, or frame-rate measurement is claimed.

## Executed proofs

| Area | Executed evidence | Scope |
| --- | --- | --- |
| Expedition | Earned seed-6 camp, lamp and separate Light Kept return; natural seed −8 paired lights; seed −117 Pilot Cut and traversable save/reopen. Selected trailmark gives a bearing but does not promise a route through a wall. | Real deterministic terrain and player actions in the Kotlin host simulation. |
| Inventory | Pilot Cut with 8,192 terrain edits can replace one edit with another while gaining two Stone, and refuses if only one fits. | Success and refusal exercise exact stock, edit ledger and save bytes. |
| Portable saves | Earned version-3 Mossbound Pick and held jump survived copying into a vacant slot. The restored world matched 62 live ticks, including Stone mining in seven work ticks. | On-disk host save paths, not Android's system picker. |
| Endurance | Three actual routes of 524,288 fixed ticks each; 192 byte-identical comparison points; largest test save 1,496 bytes. | Deterministic host save/reopen, not mobile real-time duration. |
| Rain | 368,640 paired fixed ticks and 6,144 exact save snapshots; 41 matched regrowths. Regrowth used 42.3% fewer procedural height calculations within this fixture. Single-column shelter queries matched 17,442 comparisons. | [Exact host operation counts](GENESIS_RAIN_BENCH.md), not timing or frame rate. |
| Graphics | Shared C++ tile packing tested over 4,096 byte/position combinations. Software Vulkan field atlas compared 4,096 real terrain-derived pixels with an independent oracle. | [Field atlas](GENESIS_VULKAN_HOST.md), not an Android or gameplay screenshot. The standard game still renders with Android Canvas. |
| Audio | Authentic terrain cover and dwell-time tests drive the original rain-score transition. Synthesized audio was checked for bounded samples and reproducibility. | [Score notes](GENESIS_SCORE.md). These are not speaker recordings. |
| APK | Standard release variant built unsigned as version `0.1.0-dev`, APK SHA-256 `0e2599fc17ee098dba21ac7f31bc120209482492479a7f1ccc014ad5e176bda0`, reproduced byte-for-byte in a fresh path. The checked build source is `586ca852d1b946dbb408fa2bf3b284b2d275657a`, before the scalar shelter change. | [Artifact and recovery notes](GENESIS_RELEASE_RECOVERY.md). This APK is not installable or publishable. |
| Native controls | Recent standard app and instrumentation built; detached touch-stream, slider speech state, hotbar focus and camera proofs are included. Wrapper passed 41 fake-ADB cases. | [Evidence matrix](GENESIS_UI_EVIDENCE.md). No current native assertion, fold or TalkBack session ran. |
| Release safety | Credential-free 12 signing and nine publication mock cases; actual SDK manifest checks enforce the app's private startup provider only. | No owner key, Android installation, or publication. |

The next release decision requires exact-source hosted CI with jobs that
actually run, the owner's pinned Android signature, installation and
save/reopen on a qualifying Android target, and gameplay captures and
integrity readback from that same APK.

### Follow-up from the same work period

The staged `3bbe612874aa5aa93a5eb68e34251afd7aecaeda` source passed
`surveyLivingReturns`, `benchmarkEnduranceReplay`, `lintRelease` and
`assembleRelease` with the scalar shelter check. Its standard unsigned APK
SHA-256 is `76c180adbed3050fb567ce375a044e7f3e82383094f88d55ad97a67e92f25db3`;
actual SDK inspection confirmed the expected private provider and
non-debuggable development variant. This latest APK was not installed,
signed with the owner key, or independently reproduced in a second path.

The bounded Living World **preview** survey examined 32 fixed windows. It
found no geometric round trip among the 22 graded exposed targets in this
particular sample: 17 had no outbound path and five were one-way. Nine
exposures were not graded. That is not a probability or an Android traversal
result, and it does not rule out geometric returns from a deliberately
anchored gallery mouth.

The [developer gallery transect](evidence/genesis/living-gallery-seed42-preview.png)
renders 23,296 actual preview cells from seed 42 with real preview-world X
coordinates outside the map. All sediment, gallery and crust sample rectangles
matched the previous output exactly, and the entire image above the ruler was
pixel-identical. It shows 184 gallery air cells and 141 shallow crust signals
in the sampled crop. It is a developer geometry plot, not gameplay or a claim
that a particular pocket can safely be reached and left in the native game.

To generate the SVG from the same preview source:

```sh
gradle --offline :core:livingStrataMap --args="42 /tmp/living-gallery-seed42-preview.svg"
```

An independently anchored fixture does find a reversible route: Tiny seed 3,
the west-facing mouth at preview X 179, searched in a fully inside 41×33
rectangle. The exposed Lumen at (143,24) is reachable from the outside footing
(180,4) by 37 geometric steps each way under SHORT_STEP; the stricter
LEVEL_ONLY control cannot leave. Every sampled footing and head clearance
was checked, the reverse route is exact, and maximum vertical change per step
is one tile. A separate negative control flags an entire crop as out of bounds
when the intended mouth falls outside Tiny, before any Tiny-plan sampling.
This does not change gallery generation, legacy save bytes, or native player
movement. The developer image above is seed 42, not an image of this route.

The optional Living World preview accessor applies a conservative footprint
check before looking at planned tiles. It reports disabled galleries, requests
whose mouth or full study rectangle would leave the preview, or the existing
bounded geometric report. It does not clamp a small-world crop and has no
player-controller or save path. Tiny seed 3 and Medium seed 42 match the
existing reports, with a ceiling of 1,362 tile reads per study (41×33 cells
plus up to nine footing reads) and no more than eight candidate targets.
Out-of-footprint negative cases use zero plan tile reads.

The [Tiny seed 3 gallery detail](evidence/genesis/living-tiny3-mirrored-gallery-preview.png)
uses that bounded preview accessor for the 1,353 sampled tiles and the actual
reversible witness. One centerline is drawn because the outbound and return
strokes follow the same cells. The ring, dot and square separate the start,
sampled face and Lumen. This is an independently checked diagram of a graph
witness, not gameplay, simulated mining or terrain rendered by Android.

To reproduce its SVG, verify the cell hash and both directions of the trace:

```sh
gradle --offline :core:drawTinyGalleryWitness --args="/tmp/tiny-gallery-witness.svg"
python3 tools/verify_tiny_gallery_svg.py /tmp/tiny-gallery-witness.svg
```

Use a new output path: the generator refuses to overwrite an existing SVG.
The checked 598×626 PNG is SHA-256
`ff0cf7e4baaae44bb67ca6358762c6e1da0379819f809df364d5e16a2e7893b4`.

### Later local checks

- Exact wildlife samples can be reused only for the same world instance,
  tick, terrain epoch and player pose. The simulation still chooses when to
  refresh. A controlled duplicate-reader trace produced identical lists for
  all 390 reference reads and needed 195 sampled evaluations. A real same-tick
  terrain placement changed a Mosskipper sighting and caused an immediate
  cache miss. This does not measure app-level cache hit rate or mobile speed.
- The developer Survey Table includes detached Android regressions for
  keyboard-focus handoff at the first and last samples and for parent
  ScrollView interception. A drag must scroll rather than select a cell,
  then a distinct tap must still select the expected sample. These native
  tests have compiled; their runtime assertions have not been executed
  on Android.

**Vitrial Hush** is a four-second original Steppe score with a
decoded PCM peak of 2,141, and the four established cue files are
byte-identical. An actual pristine seed −8 route moved from Lanternfen to
Vitrial Steppe and back in the same clear night. The switch was admitted
on the 24th consecutive completed tick each way, with no edits, pickups,
or save changes. The current scored build passed local release lint and
assembly as a **non-debuggable unsigned development APK**, SHA-256
`86ed46e395db3c8a7b0409ed5a72d87061138de6dd02f961293882541352c642`.
It does not satisfy the official signing, installation, screenshots or
Android audio gates.

The [local lighting profile](GENESIS_HOST_LIGHT_PROFILE.md) records three
fresh JVM comparisons for the repeated cave window and moving light
frontier. It preserves the negative tail result from one moving-frontier
fork and distinguishes the measured host workload from Android frames.
