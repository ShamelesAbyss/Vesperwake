# Reported controller axis ranges

This focused contribution is stacked on PR #65 at `213c89b545f65a2b4b4bc54b8c2a120218317ed8`. It is independent of the positional-audio, Glassback-animation and terrain-buffer contributions. Ashlan controls integration, qualification, signing and release.

## Fix and compatibility

`ExternalControls.axis` previously clamped a raw axis value directly to -1…1 while using the device's flat value as though it were already normalized. That preserves common unit ranges but saturates early or under-scales movement/aim for valid non-unit ranges. It also interprets a non-unit hardware flat in the wrong units.

The new Android-free `CenteredAxis.normalize` divides displacement and flat by the reported extent on the current side of zero. Negative displacement uses `-minimum`; positive displacement uses `maximum`. An asymmetric signed range retains a real zero instead of moving neutral to the range midpoint. Values are bounded to -1…1 before the existing dead-zone shaping.

Unit-range behavior is exact, including the 14–50 percent dead-zone clamp and the 18 percent fallback for nonfinite flat metadata. The existing rejection of uncentered/trigger-like ranges and the adapter's Float threshold guard remain. Nonfinite displacement or range extents return neutral. Output remains finite and monotonic; overshoot clamps safely.

Only the math behind the existing `getMotionRange(code, source)` adapter changes. Axis-pair choice, source filtering, stick/hat fallback, radial aim clamp, explicit Use buttons, key repeat rules, device ownership, neutral-rearm lease, disconnect/reset and keyboard/native Space routing are unchanged. No input action is synthesized and no save, setting, package, dependency or permission changes.

## Files and checks

`CenteredAxis.kt` owns the pure policy. `ExternalControls.kt` supplies raw MotionEvent/MotionRange values. `CenteredAxisChecks.kt` tests exact old-policy parity over unit-range samples, scaled displacement/flat, asymmetric signs, endpoints, monotonicity, mirrored metadata, invalid ranges and extreme values. It runs beside existing mobile-input checks in `SandboxChecks.kt`, away from the other PRs' test registrations.

The PR body records the completed full core, app/instrumentation source and SDK-free tool results. The local source compiler uses this worktree's own core, cached Android 15/API35-compatible classes and generated R/BuildConfig stubs. It is not APK packaging or instrumentation execution. No physical controller, driver calibration, device input latency or native MotionRange runtime result is claimed. No ADB, CI or review wait is requested.

Rollback restores the original adapter calculation and removes the core helper/test registration. It requires no migration and leaves Ashlan's Material Index keyboard-focus work untouched.
