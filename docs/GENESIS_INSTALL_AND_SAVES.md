# Installing a signed Genesis build

- **First standard install:** Once a verified owner-signed APK is published, install that APK. If you already have a standard build signed by the same owner, use Android's normal update process for a newer compatible release.
- **Earlier standard debug install:** If Android reports a signing conflict or cannot update the installed app, stop. Leave the installed app and its worlds in place. An owner-signed release cannot replace an app signed with a different key. Vesperwake does not yet provide a verified way to move those worlds into the owner-signed build.
- **Genesis or Vulkan preview:** Builds with their distinct preview app IDs can coexist with the standard release. Their saves remain separate and do not automatically transfer.

If a world appears damaged, leave the app and its save files intact. You can report the exact message and your build name without sharing a save file.

## Exporting a save copy

In **Expeditions → Export save copy**, choose the expedition and review the seed.
The game copies the last valid committed primary save, not unsaved live movement
or a recovered backup. It checks that the approved source has not changed before
opening Android's create-document picker. Opening that picker pauses play, which
ends any active Bell trial and temporary Wisps. The copy is a single `.vwse` file;
the game does not replace an existing world or ask for broad storage access.

Create a new on-device file if you want the copy kept offline. Do not confirm
a Replace prompt if Android offers one. The game requests local documents, but
the Android provider controls what it offers. The app does not request truncation
and refuses to send save data unless the opened document reports zero bytes
and supports a second size check.
The game reopens the new document and checks it against the exact approved
snapshot before reporting success. If the document provider errors, times out,
or the activity is replaced, the original remains intact, but the destination
may retain an empty, incomplete or unverified file. The game does not remove that file
automatically.

## Restoring into a new slot

In **Expeditions → Restore a copy**, select a local `.vwse` document. The
selected document is read-only. The game checks the envelope, checksum, save
format and decoded world before offering any destination. Review the seed and
confirm an empty, nonlegacy slot. This does not switch expeditions, overwrite
a save, rewrite the original source file, or normalize an older save's bytes.
A slot becoming occupied before the restore is refused; interrupted new files
are preserved for inspection. No account, network permission or broad storage
access is required. The real Android picker and provider still require device
qualification; local host tests cover the byte-exact import and no-overwrite
storage semantics.


### Android qualification still required

Use only a disposable device and synthetic expeditions. Export one reviewed
primary snapshot through the real system picker to a uniquely named local
document. Reopen it and verify the original seed, source bytes and envelope
integrity independently. Repeat for cancel, bad results, a nonempty target and
failed or delayed provider readback. The UI must leave all original slots
alone apart from ordinary lifecycle autosave, recover from a blocked provider,
and never display a late success after Stop. Do not replace a user's file
to test the provider. The `portableDocumentContract` instrumentation is
intentionally narrower, testing admission and the process lease without I/O;
host `:core:check` exercises non-destructive file writing on synthetic files.

**Controls → Reduce weather motion** is off by default. Turning it on hides the
moving rain streaks and wet-lamp accents. Weather rules, visible lamps, terrain
lighting and warnings are not disabled. This preference is separate from world
saves; it is not a performance measurement or an operating-system setting.

### Deterministic host replay

With the pinned Gradle 8.11.1 and configured Android SDK, run
`gradle :core:benchmarkEnduranceReplay`. This drives three worlds through
524,288 fixed ticks each, comparing repeated save/reopen with a continuous
control every 8,192 ticks. The host run matched byte-for-byte across 192
checkpoints; its largest test save was 1,496 bytes. These are scripted routes
and save comparisons, not Android runtime, device performance or a guarantee
that arbitrary player saves stay that small.

The far-east wall has a dedicated save round-trip regression: a legal analog
position at the collision boundary reopens byte-for-byte, and positions that
touch or cross bedrock are still refused. This changes neither the save
format nor the wall's collision behavior.

The host suite also exports an earned version 3 world while its player is
mid-jump with the Mossbound Pick equipped. It imports a byte-identical copy
into a vacant slot and compares 62 live ticks against the uninterrupted
world. The held jump lands without immediately retriggering, and the same
Stone tile takes seven work ticks in both worlds. The donor, unrelated sibling,
and imported on-disk checkpoint stay untouched during the comparison. This
tests the game’s save layer, not Android's document-picker behavior.
