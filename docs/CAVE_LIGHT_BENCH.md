# Cave lighting host benchmark

Run `com.shamelessabyss.vesperwake.core.BenchWindowKt` on the compiled core test classpath. The fixture locates real generated cave terrain, sets a valid encoded player position there, walks back and forth across two tile columns, and commits one reachable terrain edit directly at tick 100. Each 240-tick run samples the same 48×28 viewport and hashes 50 lookups each tick. The comparator alternates order, checks identical light digest and final save, and reports 8 warmup pairs and 21 measured pairs. This compares whole replay times using cached vs. uncached versions of the same lighting computation, not a renderer or physical phone.

One Linux amd64 JDK 21.0.13.1 run on 2026-12-16 found 211 repeated keys, exact digest 7461081758328340875 and p50 / p95 of 11.95 / 15.64 ms uncached versus 1.63 / 2.27 ms cached for the whole 240-tick trace. These are cloud-host wall-clock results, not frame rate, GPU performance, or Tensor estimates.
