# Living World development composition

This is a developer-only, deterministic model layered on the exact gallery sampler from #63. It is not a new game menu or a modification to an existing save. Tiny/Small/Medium/Large/Huge/Titanic now carry different aligned coordinate limits. Strict numeric input refuses out-of-range signed 64-bit values; explicit text input uses domain-separated SHA-256 of exact UTF-8 octets. Optional preview galleries and mutually exclusive Glassblight crust / Hushwell damping signals have independent versions. No selection is inferred for existing worlds.

The sampler rejects out-of-bounds coordinates before loading anything. A preview cache owns up to 32 chunks; one sampling operation may transiently own one more while replacing a least-recently accessed chunk. There is no prefetch or full-world allocation here. Physical mobile memory/performance has not been tested.

A supported-geometry trail witness separates outbound-only paths from round trips. It is deliberately bounded and does not prove controller/physics reachability, insulation, fall safety or availability of resources in all seeds. For a counterexample outside that simplified graph, a separate Sandbox host fixture reached a lower ledge under fixed controls and failed to climb an eight-tile shaft without altering terrain.

Host evidence: 82,944 mode/seed/chunk cells, 30,720 exact composed samples, cache parity with exact repeated output, flat/headroom/drop route tests. The standalone `gradle :core:livingStrataMap --args="42 /tmp/seed42.svg"` uses actual developer samples and labels the diagram as a diagnostic only, not in-game rendering.
