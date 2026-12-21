# World-switch qualification

Keep release blocked. The 30025 Android 37 control exhausted the 330 second shell deadline after the last measurement and before the success marker. That lane failed and did not attempt the last cabin actions. The original 15-change run did finish first. Do not count the control as an additional successful test.

## Before the fence correction

[30025 job 156794449521](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/50806776015/job/156794449521) used a disposable full-image x86_64 emulator at 541 × 1199, density 210. The two Continental slots have independent histories on 40101. Slot 3 uses Classic. Fresh main windows are retained. Inspect the guest source fingerprint and Vulkan device from each run separately.

|30025 phase|First native bytes|Last native bytes|Notes|
|---|---:|---:|---|
|15 idle samples|26,567,280|26,621,056|One world|
|15 pairs of screenshots|26,785,056|26,823,376|Compositor and field copies|
|15 changes without captures|32,812,672|99,596,384|15 activities retired|
|6 quiet samples|98,716,528|98,714,960|Two collection requests before this phase|

The last switch report shows 16 opened devices, 15 destroyed and zero held. The comparable standard sequence settled at 98,683,712 native bytes. Capture cost alone is insufficient to account for this change. On Android 35 the compact, wide and return groups held two, one and one devices respectively. Count those separately. No physical Fold attribution.

## Next independent comparison

30026 clears completed frame-slot submissions before reuse. A separate present fence must still signal before reset. Failed submit, unconsumed acquire and unknown presentation remain fail-closed. The host regression reuses a fence for another image before the first is reacquired. This is a lifetime correctness change. It does not establish the allocation owner.

The 15 idle samples and 15 capture pairs run in their own clean process. The separate 15 no-capture switches use the original timeout. Both start with one baseline point. Check switch-reference.tsv (31 samples) and switch-control.tsv (22 samples), absolute elapsed time, private dirty, native and managed allocation, RSS, graphics summary, activity, slot, Java threads and descriptor count. A value of −1 is unavailable. The last six control samples follow test-only collection. A held reference to the first screen in the capture phase cannot affect the switch phase.

RiverOwners is compiled only in disposable x86_64 debug River builds. Each log record contains monotonic milliseconds, owner kind, anonymous process-local ordinal, event, process malloc bytes and one optional value. The atlas value is combined CPU vector capacity, swapchain value counts images and hold values count quarantines. The event limit is 2,048 per process. One renderer worker may finish after the corresponding Nexus host. Pair new and gone within one PID and kind, never by address or across process starts. These are snapshots of overlapping work. Do not sum deltas as allocations.

## Decision rule

Before examining 30026 results, flag a late 5-to-15 native increase above 1 MiB, or a post-idle floor above the no-switch maximum by 8 MiB on the same image. The 30025 idle plus capture drift was under 0.3 MiB native, with about 11 MiB PSS range during warm-up. These conservative investigation triggers do not qualify a release. A release needs zero unexplained residual slope, no orphaned sessions, held devices or stale windows and per-device ceilings calibrated on repeated cold controls. Obtain matching native allocation stacks. Exercise 30 and 60 changes, mixed sizes, resize-only, lifecycle-only and longer active play. Validate presentation, absence of black frames and input after each transition. Keep physical display timing and audio separate from emulator results.
