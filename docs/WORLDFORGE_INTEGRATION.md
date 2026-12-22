# WorldForge in Vesperwake

The production integration brings forward the playable Overdrive engine work
and the tested Moonrise II stack. It does not promote the Overdrive app ID,
development signer, private test saves or measurement UI. No production APK
is published by this integration.

## Player-facing contract

- **New empty slot:** Classic is the default. Select Continental explicitly to
  choose WorldForge terrain and one of its seven sizes. Signed seed or random
  seed selection still works. Named field-route buttons use Classic because
  their terrain, POIs and encounter scripts are authored for it.
  River QA offers three explicit Overdrive routes in the same planner from
  New expedition, Worlds and Pause → Worlds. Moonfir Grove, Honey Saint
  and Spring Hollow select Tiny, Medium and a signed seed. Creation still
  requires Create. New expedition chooses the first vacant numbered slot
  among six. Continue respects the remembered world and existing original.
  On an empty installation it opens the planner. The displayed profile
  comes from the verified envelope. The three earlier numbered paths and
  the original filename are unchanged.
- **Existing slot:** use the generator recorded by the save, never a slot
  number, application flag, or a seed heuristic. Classic `VSPR` remains on
  Classic, including the native VSPR4 Water Road journal. Continental uses
  `VPC1` with its native profile revision, unique world ID, seed and size.
- **Save ownership:** Rust owns terrain, collision and the sole edit journal.
  On creation, a detached native encoder makes the initial snapshot without
  changing the live runtime, joining audio, or attaching a surface. The
  app changes active slots only after a vacant-slot write and exact committed
  readback. Unknown or damaged formats fail closed.
- **Compatibility:** an older APK does not understand newly created VPC1
  saves or new VSPR4 Water Road state. Do not install old builds over new
  saves to test migration. Do not copy a VPC1 blob into a second playable
  slot under the same world ID. The existing portable transfer path is
  Classic-only until WorldForge copying has its own identity policy.
- **Terrain/rendering:** generated and edited cells resolve through the same
  authoritative world. Publish the native viewport on the game lane, then
  use that immutable viewport for Vulkan. Preserve ore concealment and
  avoid reading a newer native world while drawing a Continental frame.
  The current tile palette does not implement Continental fluid physics.

## Integration provenance

- Standalone EIDOLITH [WorldForge PR #1](https://github.com/ShamelesAbyss/EIDOLITH/pull/1),
  exact engine head `2c383eb3788c2542c59826b0728c246c41228841`.
- Vesperwake Moonrise II: PRs #169, #170 and #172, exact stacked head
  `fc312dbe8b7a33f7678dc2642450f7c3ece77122`; already incorporates #171.
- Physical precursor: isolated Overdrive `2394aef` confirmed Direct Vulkan,
  distinct worlds, rotation and save/reopen on the Fold. That does not
  qualify the production selector or imply locked 120 FPS.
- Moonrise III (#173) and later work should rebase on the resulting main.
  Do not re-merge Moonrise II commits from an older base.

## Qualification

Before release, exercise Classic and multiple distinct Continental slots;
include same-seed isolation, mining edits, save/reopen, rotation, fold and
recovery. Hosted C++/Rust/JVM tests and a native ARM64 build are not a
substitute for the physical check. The frame budget at 120 Hz is 8.33 ms.
