# Mobile input transition

The first checkpoint is a pure Kotlin input model, independent of Android Views and save bytes. Two bottom thumb regions independently claim pointers by ID. A stick begins at the touch origin, applies radial dead zones and analog gain, and releases only its own identity. Mirrored and resized controls clear pending gesture state. The top and center cannot activate either stick. Two explicitly admitted spare touches can report a bounded pinch ratio without moving or aiming.

Aiming is inert: mining requires the explicit mining mode and a held Use action. Losing aim clears a hold. The game receives analog horizontal input; legacy discrete callers retain exact unit semantics. The local checks cover simultaneous four-finger input, wrong IDs, dead zones, stuck input cancellation, zoom bounds, explicit mining gating, fractional movement, and save/reload. Release requires Android verification of actual two-pointer gestures, menu exclusion, folded/wide layout and controller accessibility; this checkpoint alone does not change the Android UI or claim those items.

## Android overlay candidate
Default movement buttons are replaced with two floating translucent handles. Native Jump, Use, Tool, Craft, Sound, Guard, Survey and Info are arranged over the world. Clear upper fingers can pinch, and the worker revalidates the aimed ray against live terrain before mining or placing. The reticle uses the same grid algorithm only against the renderer's snapshot; it never authorizes an edit. The game reset cancels controls on resize, focus loss and modal entry.

This draft adds a real Android two-pointer smoke test, requiring concurrent input evidence, aim still held when movement releases, neutral after final release, and actual position offset in saved data. It does not yet claim a passed emulator run. Optional fixed grips, settings interface, controller qualification, adjustable opacity and assisted traversal still need implementation and verification.
