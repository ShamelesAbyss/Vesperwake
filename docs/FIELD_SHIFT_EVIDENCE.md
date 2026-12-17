# Field Shift verification

- **Workshop:** compact layouts can show only recipes currently craftable.
  The default still shows all requirements. Toggling the native checkbox
  retains the selected quantity and never calls Craft. The
  `workshopReadyFilter` instrumentation scenario checks those behaviors
  using Android widgets.
- **Bedline:** a stationary matte line follows the generated boundary 16
  tiles below local ground. It lies behind terrain and lighting, reveals no
  ore, uses at most 96 cached segments and one extra draw, and is omitted
  below 14 pixels per tile. The `bedline` instrumentation scenario checks
  the real painter's offscreen pixels, omitted small-scale stroke, and
  Canvas restoration.
- **Capacity recovery:** a deliberately saturated current-format host
  fixture exercises both an 8,192-item Earth stack and an 8,192-entry
  terrain journal. Crafting frees stock only. Removing one artificial
  tile to match generated terrain frees one edit. After exact reload,
  mining consumes that one edit after five fresh work ticks, and a second
  reload restores the exact bytes and counts. This is not a naturally
  collected run and touches no player saves.
- **Reproduce:** `gradle :core:checkSandbox` includes both the capacity and
  seed-0 Bedline source fixtures. On a disposable installed debug build
  with the matching instrumentation APK, set `-e scenario` to
  `workshopReadyFilter` or `bedline` when running `GenesisSmoke`.

The host suite passed. Kotlin 2.1.21 compiled the real Android app and
test sources against Android API 35 with generated resource identifiers
stubbed. The new Android scenarios were not executed; this is not APK,
device, Fold posture, render performance, or production signing evidence.
