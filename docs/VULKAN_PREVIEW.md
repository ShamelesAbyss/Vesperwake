# Isolated Vulkan frame diagnostic

Default gameplay is hardware-accelerated Android Canvas. This branch adds a separately gated developer check, not a renderer replacement. Build `gradle -PvesperWsiPreview=true :app:assembleDebug` and open **Info → Vulkan atlas** in the separate `.wsi` debug package. The Activity is private to the app, runs in a distinct process and does not open the live game or its saves. The release variant is disabled whenever this flag is enabled. Without the flag, neither the preview Activity nor its Vulkan library is packaged.

The hosted diagnostic requires successful queue present, a consumed TextureView buffer, and expected violet pixels read back directly from the Android texture. A system screenshot qualifies separately. Android texture and full screen are reported separately; an unsupported system or missing texture leaves a real failure artifact. A passed emulator result still does not show Vulkan gameplay performance, physical Tensor timings, or frame pacing.

The UI never waits for driver teardown. The sole preview worker owns any detached SurfaceTexture until native retirement. A temporarily wedged driver can delay that worker; Back still returns to the Canvas game. Driver waits cannot be bounded merely by destroying in-flight fences. See the [Android TextureView ownership rules](https://developer.android.com/reference/android/view/TextureView.SurfaceTextureListener) and [Vulkan acquire synchronization](https://docs.vulkan.org/refpages/latest/refpages/source/vkAcquireNextImageKHR.html).

## Optional compute atlas

The one-frame clear is still a separate control. The experimental build can additionally load a small validator-checked SPIR-V asset generated from the repository's original GLSL, compute the 32×32 terrain atlas into an offscreen storage image, copy a contiguous 4,096-byte proof buffer, and nearest-blit to the app's real Android swapchain. The GPU path requires compatible storage and blit formats and a present/compute queue. It never silently substitutes host pixels.

Before building the atlas variant locally:
```sh
mkdir -p app/src/wsiPreview/assets
glslangValidator -V --target-env vulkan1.0 shaders/terrain_atlas.comp -o app/src/wsiPreview/assets/terrain_atlas.spv
spirv-val --target-env vulkan1.0 app/src/wsiPreview/assets/terrain_atlas.spv
gradle -PvesperWsiPreview=true :app:assembleDebug
```

The Android test checks eight asymmetric interior texture colors. The CI runner also checks the actual GPU readback byte-for-byte against the frozen CPU oracle, and separately records a system screenshot only when the atlas is actually visible. No game scene, frame rate or hardware performance is inferred from this isolated experiment.
