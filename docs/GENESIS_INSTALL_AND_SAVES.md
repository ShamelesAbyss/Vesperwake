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
automatically. Import from the picker is not yet exposed in the app.
