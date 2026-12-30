# Convergence · Gillsong

## A keeper for the gills

In a natural gallery, leave a wild, mature stem intact and set a Lumen at its feet. Look on the opposite bank of the stem. When there is room for a Velvetdeep crown, a Mycelith will move between two small stands of fungi. Stand under the gills to see a pearl light in its hand. When the pearl rises to its cap, a second jump can catch the silk. Removing the lamp, pruning the host or building through the shelter breaks the partnership.

For a repeatable visit, start Tiny 142 in Nullbloom. The regression walk gathers flint at (42, 2) and (41, 2), makes a knife, opens the shaft at column −9, lights the whalefall at (−8, 43) and works the exposed pan. The host is at (−19, 44). A paid lamp at (−18, 43) opens the gallery west. Place it at (−20, 43) instead for an east-facing clearing.

The keeper signals existing opportunities. The Rust world owns focus recovery, the silk jump window and the lamp. The keeper cannot take a hit, spend a resource or block a tile. No new slot record, interaction command, creature inventory or collision layer is involved.

## Engine boundary

The [stable release](https://github.com/ShamelesAbyss/EIDOLITH/releases/tag/v0.7.0) and [integration handoff](https://github.com/ShamelesAbyss/EIDOLITH/blob/main/PROMETHEUS_ASTRA_INTEGRATION_HANDOFF.md) identify the [qualified revision](https://github.com/ShamelesAbyss/EIDOLITH/tree/6851ad796e3737eb67159230f6e91e65a071a9bf). Vesperwake advanced from AION `2fd856309ec4ab59da8cbd4d62896404790d1c62`. The source lock includes the exact 19-file offline crate. Run `python3 tools/worldforge_pin.py` to check all 111 entries. The host and Android jobs in [upstream qualification](https://github.com/ShamelesAbyss/EIDOLITH/actions/runs/52720587658) cover the engine. Game qualification runs separately.

Vesperwake already used wrapping multiplication for Cosmogenesis pass IDs. The refresh preserves the game's terrain conversions and adds the upstream boundary and parity test. The core, FFI and Horizon locks resolve the 0.7.0 core. Android continues to link the game adapter through the 2D FFI. No experimental 3D module, raymarcher or host art compiler belongs on the device.

| Component | Current use |
| --- | --- |
| MORPHOS | Offline distance fields, raymarching, normals, soft shadows and occlusion for the bake. |
| FLORA | Three seeded Abyssal Mycelium forms with different maturity, wind, light, moisture, nutrients and biomass. These are bake inputs. Placement reads live VEL1 habitat data from Rust. |
| ANIMA | Five Mycelith clips, 34 poses, planted contacts and projected sockets. Only frame selection and attachment placement run in the game. |
| ICONOGRAPH | Orthographic pixel rendering, Sanctuary palette, selective outlines, dithering, glow reference and straight-alpha packing. |
| ARGUS | Walk pin drift gate, complemented by independent projected contact checks and game tests for both gallery directions. |
| CHROMA | The material and reaction-diffusion tests run offline. Existing terrain materials stay in place. |
| HEREDITAS | The trait bridge is exercised in the upstream tests. No new inheritance data enters a save. |
| SONORA | Host synthesis tests only. Music and live audio routing remain unchanged. |
| DAEDALUS | Reference specifications reviewed. The game exporter keeps the current seeds, camera, lighting and growth parameters in Rust. |

## Hero registration

The greaves used to follow a fixed offset above each boot. During a high knee lift this could put the plate completely outside the painted leg. Walking and running now use the same knee center for the body and the armor. Windrunner keeps its authored joints.

A desktop replay of the original stamps found a maximum error of 15.81 source pixels and ten detached running samples. The corrected renderer matched all 288 plate centers across three gaits, both directions and both motion preferences. At least 18 of the 25 texels behind each plate were occupied. The underlying Hero sheet was byte-identical. The Android regression compares against independently recorded original knee positions.

A separate offline ANIMA two-bone study sampled 32 stance contacts. Projected support varied by up to 1.12 texels for walk, 0.56 for run and 0.52 for Windrunner. Keep contact refinement under Eden. The production fix shares joints and leaves stride timing and collision alone.

## Rebuild and check

Use the pinned Rust toolchain and a local checkout. The generator builds with locked, offline Cargo dependencies. It checks the reference contact and rig manifests, trims every pose and preserves each pivot. The two-pixel edge gutters are regenerated after trimming.

```sh
python3 -I -B tools/mycelith_sheet.py --check
python3 -I -B tools/test_mycelith_sheet.py -v
cargo test --manifest-path engine/eidolith/Cargo.toml --offline --locked --test overdrive_core
cargo test --manifest-path engine/eidolith-prometheus/Cargo.toml --offline --locked --release
```

After an ARM64 release build, use `--apk app/build/outputs/apk/release/app-release-unsigned.apk` with the sheet checker. Run `python3 -I -B tools/check_convergence_link.py --ndk-bin "$NDK_BIN"` on the producing host to compare the static library, linked ELF and APK. The exact build must still be present.

The new strip starts at row 520 of the Surveyor page. Bad data, a short stream, trailing pixels, a collision or a failed upload leaves the old canopy in place. A build with `-PvesperMycelith=false` omits the keeper and its journal entry. Check **Pause → Game diagnostics** for source identity and atlas state. A submitted pose alone cannot prove visibility.

## Measurements at the integration checkpoint

The checkpoint before adoption was `1b441891`. The initial game integration was `bc8c8cb2`. These are developer measurements.

- Windows and Ubuntu reproduced all six raw exports. The packed 1956 × 52 RGBA8 strip hashes to `e457c6b434c263530862cae8c072bce5a6351de947b8822de1797c9c0c7d9979`.
- Nine generated worlds and two historical saves yielded 42 byte-identical records. The post-migration library reopened each save, rejected damaged copies, stepped 72 ticks and reopened the result. Desktop measurements overlapped across generation, view sampling, ticks and reload.
- The Kotlin replay used 2,960 actual Rust samples from the two lamp placements, including 20 silk windows. It saw all 34 poses. The median paired change over 12 desktop JVM samples was +0.409 µs per crown encode. The keeper adds five or six quads and 406,848 bytes per uncompressed atlas buffer.
- In eight isolated desktop Vulkan pairs, all changed pixels lay inside the additional quads. At 40 and 48 pixels per tile, the CPU image comparison passed. At 30 and 60, both versions exceeded the same tolerance near nearest-neighbour sampling boundaries. Moving each texture edge 1/64 texel inward while keeping the screen edges together brought all eight static views within tolerance (87–556 of 921,600 pixels). All 48 additional camera samples passed the same 1% threshold. The worst near-tie still differed on 8,938 pixels. These results establish neither Android frame time nor sustained Fold performance.

The unsigned ARM64 build completed 116 Gradle tasks. The linked symbols matched 2,381 Rust entries from the archive. Re-stripping the linked library reproduced the packaged 8,424,360 bytes exactly. The APK grew by 17,653 bytes against the Catkin build. Both carry the pre-bump code for development only.

## Android evidence

The second unsigned ARM64 build at `1bd4de8f` passed 116 Gradle tasks. Its 8,424,360-byte stripped native library matched the first build, and the APK still contained the same 34 poses and three plants.

In the [first Android 15 guest visit](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/52731978153/job/163203517680), the keeper was visible to the left of the Hero. The compositor crop at tick 1534 contained 299 lilac pixels, 139 violet pixels and 117 coat pixels. At tick 1782 the same visit recorded the saved harvest. The top belt covered part of the crown on the 988 × 1024 capture. **Pause → HUD style → Hide idle belt** keeps the center clearer after five idle seconds. Touch exploration leaves it visible.

That job failed. The activity recorded the two keeper measurements in the visit trace while the shell checked the instrumentation output. The corrected test reports the same measured result in both places. The capture reader requires one visit with the keeper, both Lacewing images and the harvest in order. The [corrected Android 15 visit](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/52736531005/job/163218942607) passed on software Vulkan at commit `4130e737`. The actual test merge was `cf623dd9` over Buttonwood. A second reader counted 216 lilac, 142 violet and 89 coat pixels in the saved PNG at tick 1534, matching both reports. At tick 1805 pruning changed moss from 1 to 3, Lumen from 0 to 1 and axe durability from 24 to 23. The save succeeded and sibling slots were unchanged.

This automated visit launched the lit Whalefall save. It verifies a specific underground rendering and interaction path. A separate compact Nightjar test missed two descent samples during a different cold reopen. Full regression and signed upgrade gates still apply.

In the [compact Flight replay](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/52742181851/job/163237899373) at `c02077a4`, requesting a screenshot after measuring both poses preserved samples at ticks 1179 and 1186. The first cold glide ended early. A second attempt produced ticks 1564 and 1570. Both measured descents were 0.043 tiles per tick and landed with stock unchanged.

The [Reeds replay](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/52742181851/job/163237899270) completed six launches under the original deadline. Surveyor took 465 ms on the first launch, with 721 ms from runtime start to resume. A different runner previously spent 12,547 ms in Surveyor. Its boot and build steps were also slow, so the difference cannot be attributed to skipping blank Hero pixels. The updated packer reproduced the same Hero bytes. This build also passed the 116-task ARM64 check and reproduced the stripped library.

The keeper remains an environmental signal. Future work includes interaction, ecological variation and further Hero contact refinement. The two display sizes, production certificate, sustained physical-device performance and signed gameplay require their own evidence.
