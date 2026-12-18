# Isolated Android WSI retirement experiment

Local patch only. Base a28aecd38f64fb03abfbf51ced8700e875624186 with the direct
WSI frame evidence gate (frame source/header from hosted QA head
0fd6c9904a453f86a8698347c99adc9f2d367c90) and the independent retirement
contract patch c98100e7fe4f7321b40c21d0246696d83d352acd21c828ab48a572d860e62016.
Do not cherry-pick that QA workflow into stock. This scoped patch expects
the frame-gate and retirement header pre-applied. Nothing published.

The explicit retirement flag can only be used with existing isolated
Strata/JNI debug (not Field or AHB). Pass
-PvesperEidolithRetirementLab=true with normal Strata flags and request
eidolithRetirementLab=true in the existing Strata instrumentation. Do not use
other instrumentation flags for the same run. The ordinary launcher, game
behavior and legacy lab paths are unchanged; no release variant is allowed.
CI and physical owner APK procedures are unchanged; do not use ADB on the
owner device.

The lab requests one visible TextureView buffer using the ordinary Vulkan
clear command. It negotiates the complete EXT dependency set and device
feature bit for the selected physical device before device/queue work. This
probe supports the EXT route, not KHR-only aliases. Unsupported capability is
an explicit EIDOLITH_WSI_RETIREMENT_UNSUPPORTED outcome, not verification.
A consumer view observer must see a new texture and native polling must
positively prove render fence and separate present fence completion before
EIDOLITH_WSI_RETIREMENT_LAB_PASS. No panel FPS measurement or pixel proof is
implied. No second frame or reuse is permitted within each session.

Uncertain acquire/present, retirement timeout and driver error retain that
generation's device, window, swapchain and payload rather than call Vulkan
destruction without proof. A process-wide single claim survives worker loss
and blocks another fenced generation if one was quarantined; clean retirement
clears the claim. Pending status uses at most eight ordered polls with no
presentation-fence wait. Scripted test stubs do not prove those driver methods
or destruction calls return within wall-time bounds. Render/acquire waits are
the existing worker-only bounded waits for the fenced mode; legacy waits
remain unchanged. The callback wait on the Kotlin test is bounded and occurs
on the same isolated worker after the TextureView update, never on UI.

Host strict C++17/UBSan verification of the actual one-shot owner using
scripted Vulkan calls:
    c++ -I<host-Vulkan-headers> -std=c++17 -O2 -Wall -Wextra -Werror \
      -pedantic -pthread -fsanitize=undefined -fno-sanitize-recover=undefined \
      tests/eidolith_wsi_retirement_lab_owner_test.cpp -o /tmp/eid-retire-owner
    /tmp/eid-retire-owner
Also checked both opt-in and original WSI translation unit paths against real
Vulkan headers and host mock Android/JNI declarations; the changed Android
runner and new test object passed Kotlin SDK typechecking. The production NDK
link and actual emulator/physical runtime of this new route are not verified.
