# EIDOLITH Strata native WSI identity (debug-only)

The metadata helper and worker-confined JNI getter are host-tested; Android
execution is a separate gate. They do not authorize a physical capture or
collect telemetry by themselves. It binds a trace to the GPU that Vulkan actually selected for a
live diagnostic session, rather than a user-supplied Android model or driver
label. It is a model/driver configuration tuple, not a unique handset ID.

## Canonical wire field

`vkws1:` followed by eleven fixed-width lowercase hexadecimal uint32 words,
in the following order: device API version; raw driver version; vendor ID;
device ID; device type; driver implementation ID (zero if unavailable);
selected queue-family index; chosen surface format; chosen color space; live
swapchain width; live swapchain height. The resulting 94-character ASCII token
fits the current pacing context's 96-character identifier. No GPU/driver
name or info, installation/Android identifiers, UUID, pipeline cache data,
serial, OS strings or other Vulkan fields enter the token. Zero driver version
or missing implementation ID can be recorded but cannot qualify physical
metadata.

Khronos's [device properties reference](https://docs.vulkan.org/refpages/latest/refpages/source/VkPhysicalDeviceProperties.html)
defines numeric configuration fields. Keep the vendor-encoded driver version
raw rather than decoding it as a Vulkan API version.
[Driver properties](https://docs.vulkan.org/refpages/latest/refpages/source/VkPhysicalDeviceDriverProperties.html)
supply the separate implementation ID via Vulkan 1.2 or the relevant
extension path. The numeric tuple cannot identify a unique handset or prove
which Android display presented a frame.

## Live lab ABI

After a successful persistent `openSession`, `sessionIdentity(): String?`
returns the exact selected configuration as a copied ASCII token on that
worker. It returns null before open, after close or terminal retirement, on
the wrong worker, if the selected properties fail the allowlist, or when the
optional lab getter is not built. Rendering does not depend on valid metadata;
timing consumers must fail closed rather than inventing an identity. The
combined Strata build alone exports the getter. Standalone WSI and normal
game builds do not export it.

Vulkan 1.0 calls only `vkGetPhysicalDeviceProperties`. The implementation-ID
word is zero until a legal core or extension query is negotiated, so this
build's token cannot qualify physical metadata. The raw device API and driver
version are still useful for binding a matched emulator run to its actual
selected session. Session recreation captures a fresh tuple; no cached
identity survives retirement.

## Integration checks

1. After successful session setup, capture `vkGetPhysicalDeviceProperties`
   for the selected device, and pass in the actual selected queue family,
   `VkSurfaceFormatKHR`, and `VkExtent2D` used by the swapchain. Pass a
   valid `VkPhysicalDeviceDriverProperties` result only if it was legally
   queried for that same device using the negotiated core/extension path;
   otherwise pass null. Do not opportunistically use an unenabled Vulkan
   entry point to fill a label.
2. Retain the fixed token with that worker's session, expose a copy through
   a lab-only JNI getter while that session is live, and invalidate it on
   retirement, resize, or recreation. Return no token on a failed encode.
   Do not retain a Java string or expose a native pointer/opaque device
   handle. `Token` is NUL-terminated ASCII suitable for `NewStringUTF`; raw
   Vulkan structs are not an ABI.
3. Bind the emitted token and reported trace dimensions back to the trusted
   session metadata. The existing human-readable `device_profile` is only
   an operator label. Do not let legacy label-based traces qualify as
   physical metadata; preserve provenance as a separate, independently
   checked input. Keep artifact, route, sample, and presentation-source
   verification as independent checks.
4. `PhysicalGate::eligibleMetadata` means the exact tuple is bound under
   an independently verified hardware origin, not that a physical target
   test, sustained pacing, panel presentation, or release readiness passed.
   A caller must never mint that provenance by seeing a GPU name, matching
   numbers, or accepting an unverified flag. CPU/virtual device types and
   known software/virtual drivers cannot pass this gate. A match is
   structural, not a signature.

Run `bash tools/check_eidolith_wsi_identity.sh` with C++17 and Vulkan headers.
The host test uses only synthetic values. It performs no Vulkan calls and
does not read device information.
