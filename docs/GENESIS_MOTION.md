# Lantern stride: the surveyor's movement becomes visible

The surveyor keeps the original hood, coat, visor and lantern. Only the
boots and lantern shift with the stride. The source of the phase is
horizontal distance the player really traveled on confirmed contact
ticks, not pointer displacement, camera movement, render time, or an
input attempt that is blocked by a wall. A short stationary interval
settles the boots back to idle. Airborne ticks tuck both boots instead
of playing a walking cycle.

The world worker records the positive/downward collision already being
resolved by physics. It performs no additional collision or tile
queries and does not use that cosmetic flag to make a movement or save
decision. The renderer blends the last two bounded pose values only.
Reduced Android animations, closed world panes, modal menus, focus
changes and paused/replaced worlds fence decorative pose history. Idle
is the original shape, not a new stand-in.

The host tried real seed-6 movement, stopping, jumping and a blocked
wall. It checked duplicate and missed ticks, world replacement,
reduced motion and save neutrality. In an independent paired replay,
the old and new physics produced identical ordered v3 save bytes
through 3,072 fixed ticks, three seeds and repeated reopen cycles:

`9ef74dd00fe366fdcc785512534fd95d0c83369811fe28df828a85b7d66bf647`

The debug `surveyorStrideCanvas` scenario compiles a detached pixel
comparison against the legacy idle shape plus signed boot/lamp movement,
bounds, invalid inputs and Canvas restore checks. It has not executed
in Android for this checkpoint. The native app still uses Canvas; this
is neither physical device performance nor a gameplay capture.

To repeat the paired test, compile
`tests/SurveyorStrideReplay.kt` as a separate Kotlin 2.1.21/JVM17 program
against the core jar from before the stride change and against the core
jar after it. It hashes every ordered saved snapshot as raw bytes and
decodes a snapshot every 117 ticks. Compare the two exact output hashes;
the test does not estimate frames, wall time or visual quality.

## Optional high-visibility control preset

Mobile Controls now offers **Load visibility preset**. This is an explicit
editor action: it drafts larger sticks (at least 68 dp where the pane
allows it), at least 92% opacity, and less moving weather. It preserves
higher visibility settings, handedness, sensitivity, thumb zones, haptics,
auto actions, camera gestures and immersive mode. It does not change the
OS animation setting. The normal **Apply** action remains the only save
path; closing the dialog leaves saved controls alone.

The host checked 72 profile cases, preserving all unrelated canonical
values and verifying that repeated application is idempotent. The
detached native proof checks actual slider/screen-reader states, basic
large-text layout and the absence of preferences access from the editor
button. It compiled but did not run on Android here.

### Disconnect before the next jump tick

A gamepad jump has a one-event queue associated with the device that
offered it. Losing that same device cancels the queued jump even if A
was already released. Losing an unrelated device must not cancel it.
Focus, menus and viewport resets cancel both input queues; device loss
only cancels its pending gamepad jump. Touch, accessibility and keyboard
continue through the existing separate direct path. A tick consumes both
queues once, so simultaneous input cannot accidentally jump on the
following tick.

The bounded host runner samples the actual queue on a worker thread:
`kotlinc -jvm-target 17 app/src/main/java/com/shamelessabyss/vesperwake/QueuedGamepadJump.kt tests/host/GamepadJumpCheck.kt -include-runtime -d /tmp/vesper-jump.jar && java -jar /tmp/vesper-jump.jar`.
The extended detached Android input-event probe also builds with the
instrumentation package. A queued synthetic remove event is not physical
controller testing.

A separate JVM race fixture runs two worker threads against the actual
queue while the caller offers a jump. Across 12,000 barrier-started
rounds it exercises matching disconnect, unrelated disconnect, empty
queue, and coexistence with direct input. In the recorded run, the
consumer won 1,501 matching-device races and the cancellation won 1,499.
There was no duplicate consumption, phantom jump, or lost direct input.
The counts are scheduling observations, not a fairness guarantee or
Bluetooth/Android input-driver evidence.

Compile `tests/host/GamepadJumpRaceCheck.kt` with
`app/src/main/java/com/shamelessabyss/vesperwake/QueuedGamepadJump.kt`
using Kotlin/JVM target 17; then run its main. See the
[recorded fixture output](evidence/genesis/closeout/gamepad-queue-race.txt).
