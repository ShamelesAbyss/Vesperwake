# PRISMA: anywhere-on-half floating controls

## Baseline and behavior

This focused gameplay-input contribution starts from qualified `main` at `6e2ab02edcede35b8895549bcff492890c8cd5c8`. With the default floating layout, a new touch anywhere in the left half owns movement; a new touch anywhere in the right half owns aim. The screen midpoint belongs to the right half. Ownership is latched to the Android pointer ID at touch-down, so two fingers crossing the midpoint do not exchange roles. The left-handed preference intentionally mirrors the assignment.

Each floating grip is drawn at its own touch origin and follows its pointer within the existing bounded radius, dead-zone and sensitivity behavior. A fresh-install profile no longer reserves the upper screen for pinch. Optional pinch/camera gestures can use spare pointers only after the movement and aim roles have first opportunity; they cannot displace either gameplay thumb. The fixed-grip option remains a distinct accessible mode with its smaller configured zones.

## Button and panel isolation

The gameplay Field remains beneath the native action dock in the existing split-touch `FrameLayout`. Native button children retain normal Android hit testing and receive touches in their own bounds before the dock parent. The dock now consumes touches in its otherwise-empty gaps, preventing those touches from leaking through to a full-screen gameplay grip. A pointer already owned by Field remains gameplay input as it moves across a button; a fresh pointer on a button is a UI touch. Menus continue to gate Field input.

`GenesisSmoke.verifyToolbarCrossing` already checks that a held gameplay pointer crossing the Use/Craft controls cannot activate them and that a fresh pointer can activate Craft while another finger remains held. It now also exercises upper-half movement and aim plus role stability while pointers cross the centerline.

## Compatibility and boundaries

Control preferences remain outside world saves. Existing saved pinch/camera preferences and handedness are retained; only the fresh-install pinch default is now off so the default stick surface is genuinely full-screen. Existing fixed-stick, radial dead-zone, analog movement, aim ray and explicit mining gates remain intact. This change makes no physics, action cadence, save schema, package, asset, signing or release changes.

The right side supplies aim to the current gameplay system; it does not add or claim new weapon/combat behavior. Existing auto-mine and explicit Use preferences remain unchanged in this PR.

## Validation and limits

The core regression is registered in the existing `checkMobileInput` gate and covers top/edge touches on both halves, center-boundary assignment, simultaneous roles, per-pointer role stability across the centerline, existing dead zones and mining gating, and the fixed-grip bounds. Existing touch/button instrumentation coverage is extended, but instrumentation is not executed here. Local source/core test results and proof limitations are recorded in the PR description; no APK, CI, ADB, emulator, device or physical-foldable result is claimed.
