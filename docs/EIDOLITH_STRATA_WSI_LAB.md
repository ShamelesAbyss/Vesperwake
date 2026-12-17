# EIDOLITH Strata WSI lab: one Rust-prepared frame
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

## Controlled Android qualification (pending combined debug packaging)
- Add a dedicated, mutually exclusive debug lab mode that combines the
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
