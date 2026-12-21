# The two tides

Take two moss to a dry ledge beside deep salt water. In **Market**, watch for the sea name. **Cast line** costs nothing. You have five seconds from the first tug to land a catch. The name of the bite changes halfway through. A quick catch suits the Auroral Sea. Wait for **Late bite** in Dreadtide.

| Water | What to look for | Action | Cost | What you keep |
| --- | --- | --- | --- | --- |
| Auroral Sea | Three bright fish rise on the first bite | Net | 1 moss | 2 Lumen |
| Dreadtide | A hook raises a copper plate on the late bite | Haul | 1 moss and 1 Lumen | 1 copper ore |
| Either sea | The float dips on either bite | Reel | 1 moss | 1 Lumen |

In Dreadtide you can **Reel** on your first cast, then use the light you earned to **Haul** on a second cast. The ore goes to crafting stock. Your copper coin balance stays the same. Cooking and healing are still available when you have the supplies.

The float needs a clear second cell of sea water beneath the surface. A block placed there turns the spot into ordinary fishing water. Walking away, missing the bite or reopening before you land the catch cancels a cast without spending bait. After a catch, the remaining moss, light and ore survive a save and reopen.

## Four short walks

Use a fresh Tiny Overdrive world. Mine the two moss blocks immediately inland from your starting position. Walk to the **last dry block** and stop before the water drops away. Open Market to check the sea. These routes use the starting pick and regular movement.

| Seed | Start column | Walk to | Water |
| --- | --- | --- | --- |
| 122 | 371 | 13 blocks east to 384 | Auroral Sea |
| 117 | 371 | 13 blocks east to 384 | Dreadtide |
| 71 | −362 | 22 blocks west to −384 | Auroral Sea |
| 95 | −363 | 21 blocks west to −384 | Dreadtide |

**Lantern Supper**, Tiny seed 12, also reaches Dreadtide about 43 blocks west of spawn. Its freshwater fishing bank is east of spawn.

## Repeatable checks

The [host expedition test](../engine/eidolith/tests/nightfall.rs) earns the two moss on all four walks. It checks a blocked shaft, a missed bite, departure, a canceled line after reopening, both sides of the 150-tick transition, stale taps, actual payments and the saved result. Separate capacity fixtures exercise the final slot in each durable stack.

```sh
cargo test --locked --manifest-path engine/eidolith/Cargo.toml --release --test nightfall both_oceans
```

Rust checks the habitat at the float and both live water cells. It offers Net and Haul as Market commands 174 and 175. On RRT1 page 3, bits 17 and 18 of word 27 identify Auroral Sea or Dreadtide. Bit 19 marks the late bite, bit 20 a missing Lumen and bit 21 a full reward stack. The existing revision check covers all five bits. The marine art uses at most 15 optional scene quads in addition to the ordinary rod and float. It has no independent gameplay clock or saved state.
