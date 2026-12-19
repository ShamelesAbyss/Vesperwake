# EIDOLITH EWS1 software-Vulkan readback

This test runs the exact Vulkan scene SPIR-V committed at `bd488da8e564b3765bd49f26b64d94c33feaf70d` (SHA-256 `46b5a4e3708f7f21be726760224876dcbb1fc6dfbccb9288a99fb8d82e6be7fb`) without a window. It verifies all 6,144 compute pixels in two 64 × 48 frames against an independent rectangle/color oracle. The second packet replaces the first stone tile with AIR while retaining neighboring terrain, clipped actor, reticle, and health bar. This is not Vulkan WSI, Android compositor, physical Fold, or gameplay verification.

On a Linux system with C++17, Vulkan development headers, the Vulkan loader and an existing Mesa llvmpipe ICD:

```sh
c++ -std=c++17 -Wall -Wextra -Werror -Wno-missing-field-initializers -pedantic \
  tests/eidolith_vulkan_scene_lavapipe.cpp -o /tmp/eidolith-vulkan-scene -lvulkan -ldl
/tmp/eidolith-vulkan-scene shaders/eidolith_vulkan_scene.vulkan11.spv
```

The optional final argument is an explicit trusted path to `libvulkan_lvp.so`; it selects that driver exclusively using `VK_LUNARG_direct_driver_loading` on loaders supporting that extension. The test requires a CPU-type Vulkan device containing `llvmpipe` in its device name.

Observed: all 6,144 pixels matched on Vulkan loader 1.4.309 and Mesa Lavapipe 25.0.7 (LLVM 19.1.7, 256 bits). The official Debian `25.0.7-2+deb13u1` AMD64 package SHA-256 was `caf2f7d296b7522efe74e40a74bce762a3ce84c33b53b5e54e1248ac2e0a13a5`; extracted ICD SHA-256 was `0004262f4dc95585492d55925face67a79a7c869ad8760b42ae01bd0bdb807a2`. The ICD was loaded from anonymous memory, not installed.
