# Returning Light and Recovery Bay

This development checkpoint adds three small playability improvements and a
strictly debug-only world recovery entry. No save version, compatibility,
memorial, release configuration, or default sound preference changes.

- **Wick Reeds:** two original stationary matte silhouettes on exposed
  Lanternfen surface moss. They represent no resource or danger. Each stamp
  reuses two cached paths and never queries hidden ore. The same soil and
  save bytes remain before and after the read-only placement selection.
- **Installed-light bearing:** opening Survey now reads a coarse nearest
  beacon direction and a 0–4, 5–8, or 9–12 map-tile band from the simulation
  lane. It samples only player-placed Lumen in the current committed terrain
  state, never natural veins. It does not calculate a safe route or claim
  line of sight. If the modal closes before the read returns, its callback cannot change
  a different dialog.
- **Workshop input focus:** when a keyboard or D-pad reaches a quantity
  boundary, native input focus shifts to the remaining adjustment, not to
  the Craft action. Touch and screen-reader focus are separate.
- **Recovery Bay (debug):** a recoverable read-only expedition can be
  copied to a user-selected vacant numbered slot. The game shows the
  committed primary/backup origin and requires a separate confirmation.
  A source that changed after confirmation or an occupied destination
  prevents publication. The exact validated payload is copied byte-for-byte
  and reread; the original primary, backup and pending file are never
  changed. It never promotes a .new-only source. The new slot is not made
  active until the player asks to open it.

The Kotlin host suites passed the existing 512-seed regression, 768 Fen
columns, the installed-beacon natural-ore controls, and
file-level recovery with legacy bytes, interrupted files, and staleness.
The 224-case Workshop keyboard decision test also passed in the core suite.
The actual Android API 35 application/instrumentation source compiled
with resource identifier stubs. The separate `recoveryCopy` native smoke
scenario is ready but has not been executed on a device or emulator.

A copy confirmation is bound to its named source slot, candidate origin,
and fingerprint. Identical backup bytes in a different slot do not authorize
that source. A backup-only destination is never vacant. Both negative cases
passed on an actual temporary filesystem.

The native `wickReeds` test checks the real painter's foliage pixels,
quiet rejection and reflected silhouettes. `workshopKeyboard` attaches a
real dialog configured for 1.6× font and 300×220 dp: D-pad actions verify
focus transfers but never craft. These Android tests compile; neither
has been executed on a device or used to produce a screenshot.

All Recovery Bay callbacks require the same still-visible dialog. A stale
Confirm or Open action cannot copy or switch slots after modal replacement.
Once a valid copy is confirmed, the storage lane can finish independently
of the dialog.

A second Deep Stair host run installs its only earned Lumen in the side
wall, reloads, returns to the original surface without blocking the shaft,
and retains the surface bearing after 2,048 more ticks. This only proves
the recorded seed and controlled input sequence.

The matte reed color was adjusted for the brightest modeled skyline tones
without changing stroke geometry or adding glow. Its modeled minimum
contrast increased from 1.94:1 to 2.35:1. These are palette calculations,
not rendered-device contrast or accessibility certification.
