# Native control settings

Open **Info → Controls**. The game remembers paired thumb-zone size, opacity, dead zone, horizontal sensitivity, zone start and width, handedness, fixed or floating grip, pinch, and tactile effects without altering the world archive. Floating is the default. Settings only apply when Apply is tapped. Reconfiguring or leaving the game surface drops active pointer claims and pending tool inputs.

Single-step assist and auto-mining are off by default. If requested, the assist shadow-steps the same collision rules before committing an ordinary jump; it rejects roofs, gaps, unsafe landings, and an active tool. It does not pathfind or retry the same cell while held. Auto-mining still requires Mine mode, a valid reticle ray, and actively maintained aim; Build always requires explicit Use. Reticles do not grant edits; the simulation rechecks the live bounded grid.

Verified on the host: preference clamping, optional anchored pose, bidirectional input, exact mine/render ray policy, no save format drift, and a real one-block step with negative roof/gap/tool cases. Main app and instrumentation also compiled against Android API 35 locally; this is not an emulator or physical device pass.
