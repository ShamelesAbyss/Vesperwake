# Camera peek and transient grip visuals

The Controls menu can opt into a shallow one-finger peek begun in the upper field. It offsets render center by at most seven tiles horizontally and four vertically, returns to the player on release, and never writes the world save. The player stays in true simulation space and a two-finger pinch remains zoom, never a mining or placement action. Beginning a peek clears queued tool input and held use, and the worker checks the input generation before placing a tile or camp. Mining pauses while the camera is offset.

Released floating handles fade for at most 160 ms when system animations are enabled. Latched fixed grips and Android's disabled-animation setting don't require a release fade. Main app and instrumentation compiled as modules against Android API 35. Physical gestures and rendering on a Fold still require device qualification.
