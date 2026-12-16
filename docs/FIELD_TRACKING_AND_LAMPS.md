# Recipe tracking and fitted lamps

**Track one recipe.** Workshop can show one explicitly chosen recipe in
the Field Pack. The native choice stays a draft until Apply. Cancel keeps
the previous recipe, and No tracked recipe clears it. Stock is the game
worker's latest published snapshot when the pack opens. The pack
separates missing ingredients, full output, and an already-owned pick.
It never crafts, reserves stock, saves the choice, or overlays gameplay.

**Know which lights are yours.** The simulation forwards a one-byte
visual appearance per sampled tile: hidden, exposed natural crystal,
or player-installed. This replaces the previous Boolean raster and
uses the same draw eligibility and cache lifetime. Hidden veins still
paint as stone; an ore replaced at its original natural location
remains natural. Readable tile scales add a horizontal warm fitting
using two cached Canvas paths; the original glyph remains the fallback
at small scales. This changes neither emitted light nor the save format.

**Verification.** Pinned Kotlin host tests exercise the resource tracker,
byte-neutral snapshots of actual mined Moss, distinct ore classifications,
restoration of a natural Lumen block, and placement, reload and removal
of an earned lamp. The Android `recipeTracking` scenario checks the live
modal clock and cancel/apply/clear behavior. The `installedLamp` scenario
checks the real painter's offscreen shape and skip cases. Android API35
source compilation uses resource ID stubs; the new scenarios have not
been device-executed. No screenshot or APK is claimed.
