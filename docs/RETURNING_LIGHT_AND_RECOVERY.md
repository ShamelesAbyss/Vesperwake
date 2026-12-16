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
  line of sight. The read timeout is governed by dismissal of the modal:
  an obsolete callback cannot change a different dialog.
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
columns, the installed-beacon natural-ore/control/regrowth tests, and
file-level recovery with legacy bytes, interrupted files, and staleness.
The 224-case standalone Workshop keyboard decision test also passed.
The actual Android API 35 application/instrumentation source compiled
with resource identifier stubs. The separate `recoveryCopy` native smoke
scenario is ready but has not been executed on a device or emulator.
