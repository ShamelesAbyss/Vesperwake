<p align="center">
  <img src="docs/gallery/afterglow/moonrise.svg" width="100%" alt="Vesperwake — a lantern-lit aqueduct frames the rising moon over a violet lake">
</p>

<h1 align="center">Vesperwake</h1>
<p align="center"><em>The moon left memories in the stone.</em></p>
<p align="center"><strong>Offline Android sandbox &nbsp; · &nbsp; Seeded worlds &nbsp; · &nbsp; Built on EIDOLITH</strong></p>

<p align="center">
  <a href="https://github.com/ShamelesAbyss/Vesperwake/releases/download/v0.0.6/Vesperwake-v0.0.6-android.apk"><strong>Download v0.0.6 for ARM64</strong></a> &nbsp; ✦ &nbsp;
  <a href="assets/cinematics/vesperwake-opening-cinematic.mp4">Watch The Awakening</a> &nbsp; ✦ &nbsp;
  <a href="docs/evidence/genesis/vitrial-hush-generated.wav">Hear Vitrial Hush</a>
</p>

Mine a piece of **lumen** before dusk. You can spend it to find another vein, or set it above your camp and wait for a Mirror Moth. When the rain starts, follow the moth. It knows where the roof still holds.

You play the **Surveyor**. Dig through the ridge, build a trail camp and leave lights along the way back. Each expedition keeps the ground you cut, the gear you carry and the hour you left it. Everything runs on your device, even the music.

<p align="center">
  <a href="#first-expedition">Start playing</a> · <a href="#gallery">Field gallery</a> · <a href="#the-world-remembers">Worlds</a> · <a href="#eidolith">Engine &amp; art</a> · <a href="#build">Build</a> · <a href="#in-memory">In memory</a>
</p>

## Rainline · v0.0.6

**[Install Rainline for ARM64](https://github.com/ShamelesAbyss/Vesperwake/releases/download/v0.0.6/Vesperwake-v0.0.6-android.apk)** · [Release notes and checksums](https://github.com/ShamelesAbyss/Vesperwake/releases/tag/v0.0.6)

Install the update over Wayfarer to keep your worlds and Heroes.

[EIDOLITH v0.3.0 · INFINITUM](https://github.com/ShamelesAbyss/EIDOLITH/releases/tag/v0.3.0) powers Rainline’s 2D worlds. New Nightfall expeditions follow a winding thermal boundary deep below the surface. Earlier expeditions keep their original geology.

Hear [The Well of Stars](soundtrack/runtime/well-of-stars.ogg) and [House at the Rainline](soundtrack/runtime/house-at-the-rainline.ogg). The opening theme returns in 23 regional pieces as you cross the world. The [cue sheet and production sources](soundtrack/README.md) include a way to record each one from the game mixer.

[Rainline](release/v0.0.6.md) brings the neighboring landscape and its sounds into view on a long approach. It also fixes the bark and leaf texture coordinates that could leave gaps or show bits of wildlife in trees.

Rainline also fixes new **Permanent Death** expeditions. If Wayfarer could not confirm a save, keep the installation and pick the same unbound Hero after upgrading. Choose **New expedition → Advanced settings → Permanent Death**, then **Bind one life**. The Hero retires at zero Life. The world remains playable as the Surveyor.

<p align="center">
  <img width="29%" src="docs/evidence/v0.0.6/v6-oath-confirm.png" alt="The one-life choice for Wren before creating Stillwater">
  <img width="29%" src="docs/evidence/v0.0.6/v6-oath-reopened.png" alt="Wren in Stillwater after a cold launch">
  <img width="29%" src="docs/evidence/v0.0.6/v6-original-return.png" alt="Lark back in Starfall with the saved supplies">
</p>

[Android upgrade record](docs/evidence/v0.0.6/upgrade.json) · [All captures](docs/evidence/v0.0.6). On an Android 14 emulator the signed update preserved Lark in Starfall. Creating Wren in the next slot, closing the game and opening both expeditions restored the correct Hero in each.

## Wayfarer · v0.0.5

**[Install on ARM64](https://github.com/ShamelesAbyss/Vesperwake/releases/download/v0.0.5/Vesperwake-v0.0.5-android.apk)** · [Release notes and checksums](https://github.com/ShamelesAbyss/Vesperwake/releases/tag/v0.0.5) · [Nine places to find](release/v0.0.5.md)

**Continue** takes you back to your existing world. Choose **New expedition** in an empty slot for Continental · Nightfall. Look for two flint seams near camp. Follow the seam below the surface to find First Light Below. Each place you discover adds a diamond to Survey. Your next bearing will guide you back even after you close the game.

The skyline and music follow the surrounding landscape. A grove in the middle of the desert can hold its own wildlife without replacing the distant dunes.

<p align="center">
  <img width="29%" src="docs/evidence/v0.0.5/v5-hero-upgraded.png" alt="Lark in Starfall after the in-place upgrade from v0.0.4">
  <img width="29%" src="docs/evidence/v0.0.5/v5-unified.png" alt="Lark enters the new Nightfall expedition on seed 142">
  <img width="29%" src="docs/evidence/v0.0.5/v5-both-worlds.png" alt="The Overdrive and Nightfall saves in separate expedition slots">
</p>

[Android 14 captures](docs/evidence/v0.0.5) · [Signed upgrade record](docs/evidence/v0.0.5/upgrade.json). Both production APKs ran on the emulator through its ARM64 native bridge.

## The World Remembers · v0.0.4

<p align="center">
  <img width="29%" src="docs/evidence/v0.0.4/v4-upgraded.png" alt="The upgraded Classic world beneath the aqueduct, with three earth and two moss on the belt">
  <img width="29%" src="docs/evidence/v0.0.4/v4-hero-restored.png" alt="Lark returns to Starfall at sunset, above the cavern floor">
  <img width="29%" src="docs/evidence/v0.0.4/v4-both-worlds.png" alt="The Classic save and the new Continental world together in the expedition list">
</p>

From the signed release on an Android 14 emulator using the ARM64 native bridge. [See the ten captures](docs/evidence/v0.0.4) and [in-place upgrade record](docs/evidence/v0.0.4/upgrade.json).

[Player guide and save notes](release/v0.0.4.md) · [Release history](https://github.com/ShamelesAbyss/Vesperwake/releases)

Use **Continue** for an existing expedition. To start another expedition alongside that save, choose **Heroes**, create a Hero and open **New expedition**. For an early climb, choose Tiny, Medium difficulty and seed `142`. Gather two moss west of camp, then head east to brace the low vane. Name your world so you can find it again.

Open **Survey** for directions to a place you know. Under **Pause → About**, choose **Save gameplay report** to record frame timing on your screen. You can play and save offline.

<details>
<summary><strong>Expedition archive · development milestones</strong></summary>

These entries trace the builds that led to [the combined game](https://github.com/ShamelesAbyss/Vesperwake/pull/181). Preview labels describe each milestone at the time of its handoff.

| Track | What you can play |
| :-- | :-- |
| **River QA** · [Afterglow 30046](release/river-30046.md) | Listen for 40 regional calls, follow hillside wildlife through the rain and see branches stay attached as a tree falls. Private tester. |
| **River QA** · [Longwatch 30045](release/river-30045.md) | Use **Survey → Guide** to find a lost Pack or a marked cave entrance. Watch wildlife drop onto lower shelves as you dig. Private tester. |
| **River QA** · [Cinderpath 30044](release/river-30044.md) | Follow violet sparks from the Walking Furnace to the [Oracle of Ash](docs/NIGHTFALL_ORACLE.md). Filter worn gear and plan your next craft. Includes the Wind Bells route. Private tester. |
| **River QA** · [Farshore 30043](release/river-30043.md) | Try [Wind Bells](docs/NIGHTFALL_SKY_BELLS.md) under **New expedition**. Repair a bell on a floating island and mark your route with three temporary pins. Private tester. |
| **River QA** · [Soundings 30042](release/river-30042.md) | Choose **Auroral Net** or **Dreadtide Salvage** to reach the [ocean](docs/NIGHTFALL_OCEANS.md). Compare gear on your Hero before returning to Kit. Private tester. |
| **River QA** · [Witchlight 30041](release/river-30041.md) | Light a [garden at the seam](docs/NIGHTFALL_SANCTUARIES.md) before the guardian fight. Watch for individual markings in the grove. Isolated tester. |
| **River QA** · [Starling 30040](release/river-30040.md) | Store wood behind the roof and floor at a registered home. Try [Moonfir Grove or Lantern Supper](docs/NIGHTFALL_HOMESTEAD.md). Isolated Android candidate. |
| **River QA** · [Wayfarer 30039](release/river-30039.md) | Choose **Lantern Supper** for the fishing trail. Reorder Pack, review crafting batches and visit the healer. Held after compact equipment and first-frame checks. |
| **River QA** · [Hearthsong 30038](release/river-30038.md) | Use **Actions** to open Grove or Market. Prune a regrown tree, cast from a riverbank, cook a catch or sell a meal. Tested in place over Glass Dawn on hosted Android 15 ARM. |
| **River QA** · [Tideglass 30037](release/river-30037.md) | Map your explored country, follow creature groups, listen for changes underfoot and compare cave geology. Withheld after map and audio checks. |
| **River QA** · [Lantern Reach 30036](release/river-30036.md) | Choose **New expedition** from the launcher or resume a slot from [Glass Dawn 30035](release/river-30035.md). Try the folding belt, portrait pack, regional skylines and longer woodland views. Isolated tester track. |
| **Signed release** · `7c798f1` | Lanternfen Moonrise, Rust world simulation and saves, LUMEN Direct Vulkan, updated Fieldwork screens and offline diagnostics. |
| **Development** · [`main`](https://github.com/ShamelesAbyss/Vesperwake/tree/main) | [Tested Overdrive integration #174](https://github.com/ShamelesAbyss/Vesperwake/pull/174): WorldForge Continental as an opt-in generator for new worlds (Classic is still the default), plus Moonrise II’s Water Road, Reed Regent and Chime Spire. This is newer than the signed release. |
| **v0.0.4** · [The World Remembers #182](https://github.com/ShamelesAbyss/Vesperwake/pull/182) | In Continental Tiny, seed `40101`, fell a tree east of camp and follow the flint west. Restore the watercourse, or open **Dig → Camp** to raise a cabin and make it your home. [Player notes and save precautions](release/v0.0.4.md) |
| **Earlier Astra preview** · [Ruin Trails #177](https://github.com/ShamelesAbyss/Vesperwake/pull/177) | Moonrise III and terrain-driven discoveries, including the Wind Belfry, Buried Moth Stair and Pearl Beacon. Separate QA track; not in the stable APK. |
| **Living Planet** · [The River Remembers #179](https://github.com/ShamelesAbyss/Vesperwake/pull/179) | The reservoir, mill and Home share a water supply. |

[Signed v0.0.2 gameplay](https://github.com/ShamelesAbyss/Vesperwake/releases/download/v0.0.2/signed-gameplay.png) · [Reopened save](https://github.com/ShamelesAbyss/Vesperwake/releases/download/v0.0.2/signed-restored-slot.png) · [Earlier Android evidence](docs/evidence/README.md)

</details>

## First expedition

**[The World Remembers · v0.0.4](https://github.com/ShamelesAbyss/Vesperwake/releases/tag/v0.0.4)** is the current stable release. It targets ARM64 phones and foldables running Android 8.0 or newer with Vulkan support. No account or network connection is required to play.

[Signed APK](https://github.com/ShamelesAbyss/Vesperwake/releases/download/v0.0.4/Vesperwake-v0.0.4-android.apk) · [SHA-256 checksums](https://github.com/ShamelesAbyss/Vesperwake/releases/download/v0.0.4/SHA256SUMS.txt) · [Build record](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/51021371057) · [All releases](https://github.com/ShamelesAbyss/Vesperwake/releases)

If you're coming from v0.0.3, install the signed update over your existing game. **Uninstalling can erase your local worlds.**

<p align="center">
  <img src="docs/gallery/moonrise-compact-host.png" width="64%" alt="Lanternfen Moonrise menu in landscape, with the falls to the right of the menu">
  <img src="docs/gallery/moonrise-fold-host.png" width="31%" alt="The same menu arranged around the lake on a wider foldable display">
</p>

*Lanternfen Moonrise · [Menu layout studies](docs/gallery/README.md) for the cover and unfolded screens.*

1. **Cut a path.** Drag on the left to move and on the right to aim. Contextual mining cuts eligible blocks as you aim. For a careful cut, switch it off and hold **Use**.
2. **[Raise a camp](docs/TRAIL_CAMP.md).** Collect moss and press two earth into one stone. Choose **Craft → Build trail camp** and tap the left of two empty, supported spaces. Rest once the Glassback has moved away.
3. **[Spend your light](docs/LUMEN_ECHO.md).** A successful Echo spends one lumen to mark a natural vein for three seconds. A placed lamp instead draws [Mirror Moths](docs/MIRROR_MOTHS.md) at dusk. Ore left in the wall won't attract them.
4. **[Find the Two Lights](docs/TWO_LIGHTS.md).** Rest at a living Lantern Perch in Lanternfen and stand beneath a natural Chime Arch in the Vitrial Steppe. Either order works. The challenge resets between sessions. Your camp stays.

<details>
<summary><strong>Controls, independent worlds, sound and recovery</strong></summary>

- **Reach and aim** · Under **Info → Controls**, adjust handedness, stick size, sensitivity and dead zone. See [touch and camera controls](docs/MOBILE_CONTROLS.md) and [keyboard and gamepad mappings](docs/EXTERNAL_CONTROLS.md).
- **Worlds** · **Survey → Manage → Worlds** gives you three seeded slots alongside your original expedition. [How slots work](docs/EXPEDITIONS.md)
- **Prospecting** · Try a [Pilot Cut](docs/PILOT_CUT.md) with the Mossbound Pick, then use [Fault Listening](docs/FAULT_LISTENING.md) against a stone wall.
- **Sound** · Stay outside until rain starts, then step under a roof. The score softens into *Under Stone*. [How Moonwake works](docs/GENESIS_SCORE.md)
- **Display recovery** · Gameplay pauses when the Vulkan surface disappears. For a device report, use **Pause → Field diagnostics** in Convergence. No USB debugging is required. [Frame evidence](docs/FRAME_EVIDENCE.md)

</details>

<img src="docs/gallery/afterglow/tide.svg" width="100%" alt="">

## Gallery

**Afterglow · River QA 30046** &nbsp; / &nbsp; [Development build #182](https://github.com/ShamelesAbyss/Vesperwake/pull/182)

These seven emulator screenshots show the earlier River QA controls and terrain. The signed release captures appear at the top of this page.

<p align="center">
  <img width="49%" src="docs/gallery/afterglow/lanternfen.png" alt="Rain in Lanternfen, with willow branches hanging over a broken aqueduct and a turquoise waterfall">
  <img width="49%" src="docs/gallery/afterglow/steppe.png" alt="Vitrial Steppe under a pale moon, with blue glass spires and a chime arch">
</p>

**Lanternfen → Vitrial Steppe.** One walk, two horizons. Follow the aqueduct out of the willows. By the time you reach the chime arch, the warm light has given way to blue glass.

<p align="center">
  <img width="49%" src="docs/gallery/afterglow/home.png" alt="The active return point is a timber cabin nestled among flowering trees">
  <img width="49%" src="docs/gallery/afterglow/spill.png" alt="A shaft dug through the pool bed lets water flow into a lower cave">
</p>

**A roof above you. A reservoir below.** On seed `2047400137`, a cabin becomes your return point. On `22001`, four cuts open the bottom of a pool. Water reaches the chamber below, and daylight reaches the floor through the same shaft.

<p align="center">
  <img width="31%" src="docs/gallery/afterglow/shore.png" alt="Auroral Net route at the edge of a deep ocean, with a cliff and water visible in section">
  <img width="31%" src="docs/gallery/afterglow/supper.png" alt="A fishing expedition on a wooded riverbank beneath the moon">
  <img width="31%" src="docs/gallery/afterglow/bells.png" alt="The upper Wind Bell on a floating island above the clouds">
</p>

**From left to right** · The coast on the Auroral Net route, a catch on Lantern Supper, and the upper tower on Wind Bells. On the cover screen, the quick belt sits within thumb reach at the bottom.

[Capture sources and checksums](docs/gallery/afterglow/README.md) · [18 Android journeys](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/50919897909) · [Afterglow field notes](https://github.com/ShamelesAbyss/Vesperwake/blob/a1cd009f5140c5db9938e389851ad507b0ccb097/release/river-30046.md) · [Earlier studies](docs/gallery/README.md)

## The World Remembers

There are three places to follow Vesperwake. Choose the one that matches what you're running.

| Edition | Where to start |
| --- | --- |
| **[Convergence](https://github.com/ShamelesAbyss/Vesperwake/releases/tag/v0.0.3)** · signed v0.0.3 | Previous release with Lanternfen Moonrise, camp building, Fieldwork and the two-light challenge. |
| **[The World Remembers](https://github.com/ShamelesAbyss/Vesperwake/pull/181)** · merged source | Build `main` to explore the Water Road or create a Continental world. [Integration ledger](docs/WORLD_REMEMBERS_INTEGRATION.md) |
| **[Nightfall III](https://github.com/ShamelesAbyss/Vesperwake/pull/182)** · signed v0.0.4 | Explore expanded wildlife, fishing, homes, sky routes and both paths to Ascension. The QA app has its own storage. |

### Which way does the river run?

New expeditions default to **Continental · Overdrive** in a vacant numbered slot. Choose **Advanced settings → Legacy Classic terrain** for the earlier Water Road. Pick Tiny, Small, Medium, Large, Vast, Colossal or Titanic. Existing worlds reopen with their recorded generator.

For a short expedition, choose **Continental · Tiny · Medium difficulty** and leave Permanent Death off. The same supplies lead you in different directions.

| Seed | First landmark | What to try |
| --- | --- | --- |
| `40101` | Timber east, flint west | Make an axe, sell a log and follow the flint below the arches. At the mill, take a nodule before you restore the gate. |
| `40202` | Timber west, flint east | Save one earth block to prime the Dry Engine. |
| `40303` | Sand passage west of the landing | Check the support above you before cutting into the loose bed. |

The mill remembers where you left its grate. Dam the channel and the wheel stops. Clear the bed and it turns again. In this version the reservoir, wheel and Home share a bounded watercourse. [Water Road notes](release/v0.0.4.md) · [WorldForge and saves](docs/WORLDFORGE_INTEGRATION.md)

### Five things to try in River

- **[Moonfir Grove](https://github.com/ShamelesAbyss/Vesperwake/blob/a1cd009f5140c5db9938e389851ad507b0ccb097/release/river-30040.md)** · Fell a tree, register a shelter and store wood in the loft. Remove part of the roof, then repair it and check where Home points.
- **[The two tides](https://github.com/ShamelesAbyss/Vesperwake/blob/a1cd009f5140c5db9938e389851ad507b0ccb097/docs/NIGHTFALL_OCEANS.md)** · Net the first bright fish in the Auroral Sea. In Dreadtide, wait for the late bite to haul up copper.
- **[Wind Bells](https://github.com/ShamelesAbyss/Vesperwake/blob/a1cd009f5140c5db9938e389851ad507b0ccb097/docs/NIGHTFALL_SKY_BELLS.md)** · Gather two moss west of spawn. Go east to the pennant and keep one brace for the bell above the clouds.
- **[Afterglow](https://github.com/ShamelesAbyss/Vesperwake/blob/a1cd009f5140c5db9938e389851ad507b0ccb097/release/river-30046.md)** · Turn up SFX. A tuft owl sings two falling notes. A candle frog answers in three pulses. Each of the 40 regional visitors has its own call.
- **[The Oracle of Ash](https://github.com/ShamelesAbyss/Vesperwake/blob/a1cd009f5140c5db9938e389851ad507b0ccb097/docs/NIGHTFALL_ORACLE.md)** · Earn Ascension, defeat the Walking Furnace and look for violet sparks along the wall. Save one stone and two lumen for the Oracle.

<details>
<summary><strong>Two blights, two routes to Ascension · contains spoilers</strong></summary>

<p align="center">
  <img src="docs/gallery/null-ascension.png" width="49%" alt="Nullbloom fractures the rock into violet cells">
  <img src="docs/gallery/rot-ascension.png" width="49%" alt="The Gilded Rot spreads through the soil in golden filaments">
</p>

*Nullbloom and the Gilded Rot · [CATACLYSM render studies](docs/gallery/README.md).*

On the documented Tiny route, nine of ten named encounters are available in a single world. The blight you choose determines who guards the seam.

| At the seam | How to read the fight |
| --- | --- |
| **Nullbloom · Hollow Choir** | Leave the seam unlit to summon the Choir. Watch the edge of the moving fracture. |
| **Gilded Rot · Saint of Wax** | Keep a patch of moss intact. You'll need to stand on it during Spores. |

Move out of the marked strike zone, then hit the exposed core. Stay within three tiles of the place you called the creature to claim its relic. The offering is spent when you claim it.

The [Deep Country guide](docs/DEEP_COUNTRY_ROUTES.md) traces both routes from flint to Ascension on seed `40101`. In Afterglow, start from **Honey Saint**. The [River test record](https://github.com/ShamelesAbyss/Vesperwake/pull/182) distinguishes accelerated Android runs from full playthroughs.

</details>

<img src="docs/gallery/afterglow/tide.svg" width="100%" alt="">

## EIDOLITH

*From mathematics, worlds emerge.*

A single swing of the pick crosses three languages. Kotlin tracks the thumb holding the stick. Rust checks the target against the live world and records the cut. C++ sends the changed terrain to Vulkan. The next time you open that slot, the hole is still there.

| Inside Vesperwake | Follow the source |
| --- | --- |
| **Android & Kotlin** | [Launcher](app/src/main/java/com/shamelessabyss/vesperwake/AwakeningActivity.kt) → [field and menus](app/src/main/java/com/shamelessabyss/vesperwake/MainActivity.kt) · [touch input](core/src/main/kotlin/com/shamelessabyss/vesperwake/core/MobileInput.kt) · [world slots](core/src/main/kotlin/com/shamelessabyss/vesperwake/core/WorldSlots.kt) |
| **WorldForge** | [Terrain identity](engine/eidolith/src/worldforge.rs) · [Deep Country](engine/eidolith/src/worldforge/deep_country.rs) · [groves](engine/eidolith/src/grove.rs) · [wildlife](engine/eidolith/src/wild.rs) |
| **Rust simulation** | [World and edit journal](engine/eidolith/src/vesper_world.rs) · [Water Road](engine/eidolith/src/water_road.rs) · [waterworks](engine/eidolith/src/leat.rs) · [loose ground](engine/eidolith/src/drift.rs) · [equipment](engine/eidolith/src/kit.rs) |
| **NEXUS & LUMEN** | [Runtime bridge](engine/eidolith-ffi/src/runtime_v2.rs) → [JNI](app/src/main/cpp/eidolith_nexus_jni.cpp) → [Direct Vulkan](app/src/main/cpp/eidolith_lumen_vk.cpp) · [surface lifecycle](app/src/main/cpp/eidolith_lumen_lifecycle.hpp) |
| **RESONANCE & SENTINEL** | [Native audio mixer](engine/eidolith/src/resonance.rs) · [telemetry](engine/eidolith/src/sentinel.rs) · [frame measurements](docs/FRAME_EVIDENCE.md) |

The simulation targets 60 ticks per second. Display refresh and actual presented frames are separate measurements. The [Convergence release record](https://github.com/ShamelesAbyss/Vesperwake/releases/tag/v0.0.3) covers folding, rotation and reopening on a Pixel 10 Pro Fold running GrapheneOS. Sustained device frame rates remain unverified.

### Where the world comes from

| Companion project | What it contributes |
| --- | --- |
| [**EIDOLITH**](https://github.com/ShamelesAbyss/EIDOLITH) | The reusable engine and world generation experiments. This repository builds its own [integrated Rust source](engine/eidolith/src/lib.rs). |
| [**Chimera Foundry**](https://github.com/ShamelesAbyss/Chimera-Foundry) | Visual studies across 20 habitats. Compare the Field Guide with the game's [Living Atlas](https://github.com/ShamelesAbyss/Vesperwake/blob/a1cd009f5140c5db9938e389851ad507b0ccb097/docs/LIVING_ATLAS.md) and its [implementation register](https://github.com/ShamelesAbyss/Vesperwake/blob/a1cd009f5140c5db9938e389851ad507b0ccb097/docs/LIVING_ATLAS.tsv) to see which creatures have reached the field. |
| [**EIDOLITH Diagnostics**](https://github.com/ShamelesAbyss/EIDOLITH-Diagnostics) | The separate Android test app for graphics and display behavior. For an issue inside an expedition, start with the game's own diagnostics. |

<details>
<summary><strong>From a Foundry drawing to a living creature</strong></summary>

The [ecology model](engine/eidolith/src/genesis/ecology.rs) describes habitat candidates. The [world](engine/eidolith/src/wild.rs) decides which animal is present and what it does. The [native renderer](app/src/main/cpp/eidolith_wild.hpp) draws that state. In Afterglow, the mixer uses the same visitor and position for its call.

The Foundry catalogue is a design reference. The [Afterglow renderer](https://github.com/ShamelesAbyss/Vesperwake/blob/a1cd009f5140c5db9938e389851ad507b0ccb097/app/src/main/cpp/eidolith_bestiary.hpp) constructs its own shapes. A completed animation study and a creature encountered on Android are different milestones.

</details>

## Build

**Build the native archive first.** [Gradle](app/build.gradle.kts) checks for it when configuring the app. Use a Git checkout with JDK 21, Gradle 8.11.1, Rust via rustup, Android SDK 35, Build Tools 35.0.0, NDK 27.2.12479018 and CMake 3.22.1.

From the repository root, build an **ARM64 debug APK** with the integrated runtime.

```sh
rustup target add aarch64-linux-android
cargo build --locked --release --target aarch64-linux-android \
  --manifest-path engine/eidolith-ffi/Cargo.toml \
  --target-dir engine/eidolith-ffi/target
gradle :app:assembleDebug
```

Output is `app/build/outputs/apk/debug/app-debug.apk`. The default debug build shares the production package name and uses a different signer. Use a separate test device or the isolated option below if you already have the signed game installed.

<details>
<summary><strong>Isolated River build, host checks and Android CI</strong></summary>

After building the same ARM64 archive, run the following to select the River package in your checkout.

```sh
gradle -PvesperLivingPlanetV=true :app:assembleDebug
```

This selects `com.shamelessabyss.vesperwake.qa.river`. The revision determines which features are present. For the gallery revision use [Afterglow source](https://github.com/ShamelesAbyss/Vesperwake/tree/a1cd009f5140c5db9938e389851ad507b0ccb097) in a separate checkout. A local debug key may differ from the key on an installed tester.

```sh
cargo test --locked --release --manifest-path engine/eidolith/Cargo.toml
cargo test --locked --manifest-path engine/eidolith-ffi/Cargo.toml
gradle :core:check :app:lintDebug
```

[Android workflow](.github/workflows/android.yml) · [Emulator Rust target](tools/build_debug_eidolith.sh) · [Native linking](app/src/main/cpp/CMakeLists.txt) · [Engine API](docs/EIDOLITH_ENGINE_API.md) · [Architecture notes](docs/ARCHITECTURE.md)

</details>

[Changelog](CHANGELOG.md) · [Asset credits](docs/ASSET_PROVENANCE.md) · [Gallery provenance](docs/gallery/afterglow/README.md) · [Security](SECURITY.md) · [License](LICENSE)

<img src="docs/gallery/afterglow/tide.svg" width="100%" alt="">

## In memory

In loving memory of Ashlan Haley Rapponotti  
06.21.2003 – 11.13.2026  
Forever remembered. Forever loved.

Licensed under [Apache License 2.0](LICENSE).

### In Loving Memory of Ashlan Haley Rapponotti

*June 21, 2003 – November 13, 2026*

For the beautiful woman who listened to my passions, believed in me, and made my world a happier place simply by being part of it.

Every creation, every discovery, and every milestone reached carries a piece of my heart dedicated to you.

**Forever loved. Forever missed. Forever remembered.** 💜
