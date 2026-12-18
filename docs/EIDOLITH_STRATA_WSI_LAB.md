# EIDOLITH Strata WSI lab: bounded Rust-prepared frames
The instrumentation-only entry projects one explicit, bounded 4×4 world crop
of a Rust EDF1 frame into the existing Strata Vulkan preview. Existing canned
WSI atlas and Kotlin/Canvas gameplay remain unchanged. This is not a dynamic
gameplay renderer or a frame-rate benchmark.

The JNI call validates the byte range using the direct buffer's actual
capacity, then validates EDF1 and the crop before opening a native window.
Neither input nor Java objects are retained, and only four packed words cross
into the WSI command path. Rejection does not fall back to the canned atlas
or change the proof array. The remaining presentation logic reuses existing
worker, fence, readback, and surface retirement behavior. Hidden ore remains
Stone; the current shader intentionally renders both revealed variants alike.

## Controlled Android qualification (hosted run required)
- The dedicated `-PvesperEidolithStrataLab=true` debug lab combines the
  existing Rust JNI lab and WSI preview. Preserve both standalone modes and
  keep all lab sources/activities/native libraries absent from production.
  Select the lab ABI for both libraries and use a distinct application ID.
- Register the `eidolithStrataLabTest` source set only in that mode. On the
  existing WSI worker, own a disposable TextureView/Surface fixture; do not
  open the game or its saves. Prepare a deterministic EDL1 sample via
  `EidolithJniLab.prepare`. Limit the direct output buffer to the actual
  written prefix, allowing an explicitly nonzero output position, and invoke
  `EidolithStrataPresentation.present` with the bundled Strata shader.
- Compare each full 32×32 RGBA8 readback with the existing Strata scalar
  reference and sampled TextureView pixels (using the existing tolerance).
  Compare hidden vs. revealed ore runs; also require rejection for a disjoint
  crop and a truncated direct input, without changing the proof buffer.
  Preserve the asynchronous worker and zero gameplay dependencies.
- Report native GPU, software emulator, and host GPU validation separately.
  The host JNI guard test does not create an Android window. The existing
  `tools/check_eidolith_frame_strata.sh --vulkan` qualifies Rust material
  translation and exact shader readback independently of Android WSI.

## Camera traverse: correctness before pacing

A single-surface traverse is a correctness gate for the next checkpoint, not
evidence that the engine can yet drive a game at display rate. Move a bounded
crop across a fixed material fixture and advance only after Android consumes the current
frame and its sampled texture matches the independently expected image. Prove
the route includes visible changes: a reused prior frame must not satisfy the
next sample. Keep the existing two-image hidden/revealed gate. Neither test
opens a player world, starts gameplay or invokes production audio.

The hidden-ore control keeps a one-shot Vulkan path. The five-frame route owns
one Vulkan device, swapchain, pipeline and command pool on a single debug worker.
One present-wait semaphore belongs to each swapchain image; the worker waits for
reacquisition before reusing it. Tight bounds and malformed-input rejection apply
to every submission. The fixture rejects opening the same worker session twice,
checks that a malformed frame cannot write proof or poison the session, and
requires post-close submission to fail without altering proof.

The Activity keeps the texture alive until the worker retires native resources.
The retirement fixture detaches the actual TextureView while its worker still
owns a submitted session, verifies close-before-release, then repeats the route
against a new TextureView. This exercises Android-driven surface replacement,
not a driver-injected error or hot-resize qualification on physical hardware. Keep it out of production builds. GPU readback and
Android `TextureView.getBitmap` are still synchronized parts of each correctness
transaction. Its timing is not render time, FPS, or display presentation;
`onSurfaceTextureUpdated` indicates consumer observation, not panel scanout.

For steady-state measurements, keep correctness and timing runs separate.
First qualify cancellation, surface loss, and lifecycle churn on the target. Compare the
same ordered route, resolution, shader and presentation mode in repeated
AB/BA pairs, with a fixed warmup and raw monotonic timestamps. Identify each
backend/device and report p50/p95/p99 and missed frame budget only when the
trace supplies the relevant stage. Keep native preparation, GPU submission,
Android consumption and display presentation separate. Emulator results must
not be used as Pixel Fold performance measurements.

The seeded replay sends camera crops from one actual, disposable Kotlin world
snapshot through Rust, then compares Android-rendered frames with independent
scalar hashes. The separate no-readback smoke reuses that route, but records
only native CPU stage order and fresh consumer notifications; it does not
sample the texture or claim unique physical frame presentation. No player
worlds, game controls, or audio are involved.
