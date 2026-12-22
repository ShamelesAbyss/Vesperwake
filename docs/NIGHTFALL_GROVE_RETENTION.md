# Retaining nearby groves on the Fold

The Android world worker keeps six recent foot elevations for the current session. A native stem revision, falling pose or terrain change invalidates all six. The current view keeps at least 16 columns past each edge for falling crowns. Predictive reads stop at the native page boundary. A failed fill publishes nothing and cannot modify a strip held by an earlier frame.

The six strips retain at most 42 KiB of integer data. An in-progress fill needs at most another 7 KiB. This changes neither the simulation nor saved data.

Run the core checkSandbox task and look for GROVE_RETURNS_PASS. A 78-column synthetic viewport needed 192 initial native page requests and zero additional requests over 1,100 samples at the same six elevations. The test also checks reversals, eviction, failed fills, stem and terrain changes, switching worlds and the ends of the page range.

The local Gradle 9 run used the registered core checks with the empty JUnit discovery task excluded. CI uses Gradle 8.11.1. No physical frame-rate claim follows from this host test. Compare frame-time reports on the same Fold seed during a repeat climb before attributing any change in stutter to this cache.
