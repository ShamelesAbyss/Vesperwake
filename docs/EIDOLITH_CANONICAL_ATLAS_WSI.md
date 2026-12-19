# Canonical atlas WSI proof
This isolated source experiment is disabled by default. It does not change
the Vesperwake gameplay renderer, introduce a managed caller, or qualify an APK.
It extends the wide diagnostic with a third storage binding containing the
frozen canonical 16 by 15 grid of premultiplied sRGB RGBA8 terrain sprites.
Packets contain only pre-resolved sprites; hidden ore remains a Stone ID.

The native contract uses bytes from the trusted owner-side art bank only.
Inputs are bounded to a fixed surface and packet byte length per session.
The old two-binding path and its JNI symbols remain. Testing the additional
symbols requires a separate Debug lab caller and the same owner-thread and
surface-generation gates used by the wide proof.

## Verification
- Strict C++17 reference fixture checked transparent AIR, clipped destinations,
  alternating source pixels, hidden versus revealed ore and invalid data.
- The exact shader compiled to SPIR-V 1.3 under the Vulkan 1.1 shader target.
  It declares an 8 by 8 by 1 workgroup and storage bindings 0, 1 and 2 in set 0.
- Mocked C++ descriptor checks observed the two- and three-binding paths.
- The Android NDK link, actual Vulkan dispatch/readback, real atlas parity,
  fold lifecycle and sustained frame pacing have not been verified here.

The diagnostic swapchain can be opaque or blit across its extent. It is not a
premultiplied terrain-layer compositor and cannot replace Canvas. Verify
pixel-sized sampling, alpha blending, surface lifetime and draw order on
Android before proposing any gameplay connection.
