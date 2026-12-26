# Mobile controls · Counterlight

To keep your current setup, open **Pause → Controls**, select a role, choose **Save** and then **Apply**. An occupied slot asks before replacing its settings. **Cancel** discards the draft.

<p align="center">
  <img src="gallery/counterlight-controls.png" width="40%" alt="Exploration, Combat and Building presets with Recall and Save">
  <img src="gallery/counterlight-practice.png" width="40%" alt="Attack stick practice surface and sensitivity controls">
</p>

<p align="center"><sub>Android 14 host views · cover layout. The practice pad shows a sample touch.</sub></p>

## Fit each display

1. Open **Controls** on the display you want to tune. Choose **Exploration**, **Combat** or **Building**, then **Recall**. An empty slot loads a suggested starting point.
2. Use **Grips** to change how your thumbs engage. Open **Layout** to drag the rings or adjust their positions with sliders. Try **Actions** for gestures and **Display** for visibility. Use **Save → Apply** to keep the preset.
3. Open **Pause → Edit HUD layout** to move and resize individual buttons in the active layout. Cover and wide layouts have separate slots. The profile button cycles HUD and aim settings, including Mining and Custom. Recall saved grips under **Controls**.

## Travel while aiming

* Drag the movement stick sideways to walk. Push upward to jump. A sideways stroke has to move decisively upward before it counts. Return toward center before jumping again.
* Press **Jump** with the other thumb for an immediate jump on contact. Turning off **Upward move-stick jump** leaves the button active.
* Push down to crouch, descend in air or lower a grapple. On a timber span, one downstroke drops through one floor. Recenter before the next. Solid rock stays solid.
* Up and down thresholds are independent, from 40% to 90%. The defaults are 60% up and 65% down. Raise the upward threshold if you tend to jump while running.
* Hold a separate aim direction as you walk or jump. Start a fresh touch after folding or opening a menu.

## Aim and build

Open **Pause → Targeting profile**. Drag on the practice panel. Gold shows thumb travel and the diamond shows aim. Inside the amber circle the stick stays neutral. Practice uses no items.

| Goal | How to do it |
| --- | --- |
| Dig a shaft | Enable Smart Cursor, choose Single tile and aim straight down. Keep an exit route. |
| Clear a passage | Choose Walking tunnel and aim horizontally. The pick prioritizes headroom. |
| Cut diagonally | Choose Free angle or steer away from the assisted axes. A hollow marker means the ray has no valid mining target. |
| Place a block | Choose Aim Only and Manual Cursor. Tap the world, drag Use to refine the point and tap Use to confirm. Reach, stock and obstruction are checked again. |
| Climb a pit | Gather three timber. From below a clear dry gap choose Dig → Camp → Span 3W. Jump through and land on top. |

## Counter a patrol

In an expedition, hold **Target lock** to draw or sheathe. Tap it to acquire a visible hostile. A wall or two indistinguishable targets can release the lock. Drag the attack stick to take manual control. In **Aim and Use**, a locked press starts a strike on touch-down. **Aim Only** separates steering and confirmation.

Raise **Guard** just before a bolt arrives. A block can prevent damage without earning a counter. A reflection lights a mint ring and a diamond over the Hero. Land a melee hit within 1.5 seconds. A miss leaves the opening available. In a sweep, the best-aligned target receives the critical hit. Heavy blows and hooks can interrupt a wind-up. They cannot recall a bolt already in flight.

The gold rim shows recovery. One early tap can wait through the last six simulation ticks. Disable **Repeat attacks while held** for single strikes. Boss fights retain their own guarded return timing.

## Earlier input checkpoints

The notes below describe the original prototype and the tests planned at that time.

The first checkpoint is a pure Kotlin input model, independent of Android Views and save bytes. Two bottom thumb regions independently claim pointers by ID. A stick begins at the touch origin, applies radial dead zones and analog gain, and releases only its own identity. Mirrored and resized controls clear pending gesture state. The top and center cannot activate either stick. Two explicitly admitted spare touches can report a bounded pinch ratio without moving or aiming.

Aiming is inert: mining requires the explicit mining mode and a held Use action. Losing aim clears a hold. The game receives analog horizontal input; legacy discrete callers retain exact unit semantics. The local checks cover simultaneous four-finger input, wrong IDs, dead zones, stuck input cancellation, zoom bounds, explicit mining gating, fractional movement, and save/reload. Release requires Android verification of actual two-pointer gestures, menu exclusion, folded/wide layout and controller accessibility; this checkpoint alone does not change the Android UI or claim those items.

## Android overlay candidate
Default movement buttons are replaced with two floating translucent handles. Native Jump, Use, Tool, Craft, Sound, Guard, Survey and Info are arranged over the world. Clear upper fingers can pinch, and the worker revalidates the aimed ray against live terrain before mining or placing. The reticle uses the same grid algorithm only against the renderer's snapshot; it never authorizes an edit. The game reset cancels controls on resize, focus loss and modal entry.

This draft adds a real Android two-pointer smoke test, requiring concurrent input evidence, aim still held when movement releases, neutral after final release, and actual position offset in saved data. It does not yet claim a passed emulator run. Optional fixed grips, settings interface, controller qualification, adjustable opacity and assisted traversal still need implementation and verification.
