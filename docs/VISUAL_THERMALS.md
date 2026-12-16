# Visual thermal policy

Android 10 and newer can report a thermal **status**, not a Celsius temperature. The optional draws use full density in normal or light conditions, fewer rain marks and delayed scheduled redraws at moderate/severe status, and minimal cosmetic rain at critical or higher status. Pointer feedback remains responsive. This policy never alters world physics, audio timing, collision, the warning ring, the reticle or gameplay timers.

A warmer report takes effect immediately. Recovery drops one tier at a time after a continuous lower status, for 10 seconds from critical and 15 seconds from reduced. A missing or invalid report or a long sampling gap pauses recovery and is displayed as unavailable. Background time never counts as verified cooling.

The host exercised synthetic status flips, stale/missing readings, interrupted recovery and byte-identical gameplay replay across all tiers. App and instrumentation compiled against Android API 35 as separate modules. No actual temperatures, thermal efficiency, battery claim or physical Tensor frame rates are provided. See [Android PowerManager thermal status](https://developer.android.com/reference/android/os/PowerManager).
