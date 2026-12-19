<p align="center"><img src="art/vesperwake.svg" alt="Vesperwake: a broken moon over violet geology" width="720"></p>

# Vesperwake

*The moon left memories in the stone.*

Vesperwake is an original, offline Android sandbox about making a home in a world that remembers. Below the violet ridgeline lies **lumen**: mineral light you can excavate, carry, and build back into the dark. The **Vesper Ascension** development line adds an opening cinematic and expands the expedition through PRISMA. It is not a finished survival game.

## The Awakening

[Watch or download the original opening cinematic](assets/cinematics/vesperwake-opening-cinematic.mp4). The Android app plays the untouched 1080p master offline. Choose **Skip cinematic** to go straight to the menu; from there you can resume your current expedition, choose or create a world, replay the opening, or turn autoplay off. The source master runs 30.16 seconds at 25 fps and is silent.

## Life and Light

- **Move and aim:** Floating sticks follow your thumbs. Aim at a real block, then hold **Use** to mine or tap **Use** to place the selected hotbar material. New profiles use contextual mining while aiming at eligible blocks. The aim-only option keeps aiming separate from tool use.
- **Build a shelter:** Collect moss and press stone; a supported Trail Camp lets the surveyor recover resolve safely between encounters.
- **Follow light:** Player-made lumen illuminates caves and can expose a natural survey bearing. Survey flags remain in the current play session. A Lumen Echo can reveal natural ore reachable through air at the cost of one lumen on success.
- **Make the controls yours:** **Info → Controls** includes handedness, dead zone, size, sensitivity, pinch, optional camera peek, and other adjustments. Keyboard and Android gamepad mappings are documented; physical Bluetooth and Fold behavior remain unverified.
- **Listen, if you want:** Sound starts off. Moonwake and Glass Rain are original local pieces driven by clear night and actual rain. No account or network required.
- **Return safely:** The local expedition survives Android pause and reopen. Damaged or ambiguous saves remain on disk without being overwritten. Historical v1–v3 world data stays supported.

## Lamplit Expeditions

**Survey → Manage → Worlds** keeps up to three seeded expeditions beside your original. A new seed gets its own terrain, clock, inventory, and position. The Android test played a second world, switched back, and checked that the original save bytes stayed unchanged. Interrupted or unreadable candidates are preserved, not reset.

At dusk, Mirror Moths visit the lumen you place. They follow open air and shelter from rain. In Lanternfen, a lamp above a supported trail camp forms a **Lantern Perch**. In the Vitrial Steppe, a natural seam and clear passage form a **Chime Arch**. **The Two Lights** ties these places together in the field journal. The Mossbound Pick also supports a deliberate **Pilot Cut** and **Fault Listening**, which only answers from real ore behind an adjacent stone face.

### Inside a running expedition

<p align="center"><img src="docs/evidence/lamplit-preview-controls.png" width="300" alt="Actual Android Genesis preview: rain, violet Lanternfen, two floating grips active, and the visible mining target"></p>

From the independently installable [Genesis preview emulator run](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49756850189). The two debug app packages coexisted; the standard app's saved world was identical before and after playing the preview. This preview opens a separate world and does not yet contain every later main-branch feature.

### Earlier: Life and Light on Android

<p align="center">
  <img src="docs/evidence/genesis-compact.png" alt="Compact Android emulator gameplay with both floating controls active and the inventory hotbar visible" width="245">
  <img src="docs/evidence/genesis-wide.png" alt="Wide Android emulator gameplay in Lanternfen with simultaneous movement, aim and the displayed hotbar" width="510">
</p>

The [compact and wide emulator checks](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49747283784) verify real two-pointer input, isolated release of each control, aim-without-Use safety, saved movement and reopening. The shots above are from those runs. See [evidence and SHA-256](docs/evidence/README.md). Actual physical hinge, battery and sustained Tensor measurements are still pending.

**Gameplay renders with Android Canvas.** A separately gated [Android Vulkan diagnostic](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49744955100) presented a real software-rendered test frame. That is not a Vulkan game renderer or a GPU performance benchmark.

## Build and test

Use JDK 17 or 21, Gradle 8.11.1, Android SDK platform 35 and build tools 35.0.0:

```sh
gradle :core:check :app:lintDebug :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The debug APK is for development, not a production-signed release. See [architecture](docs/ARCHITECTURE.md), [campaigns](docs/ROADMAP.md), and [art provenance](docs/ASSET_PROVENANCE.md).

## In memory

In loving memory of Ashlan Haley Rapponotti  
06.21.2003 – 11.13.2026  
Forever remembered. Forever loved.

Licensed under [Apache License 2.0](LICENSE).

### Development: Operation Convergence

The latest published build remains **v0.0.2 | Vesper Ascension**. The [EIDOLITH v0.0.3 intake and qualification record](docs/EIDOLITH_CONVERGENCE.md) tracks engine and gameplay integration, completed checks and open Android/Fold gates. This branch is not a signed release or a native-renderer cutover.

### In Loving Memory of Ashlan Haley Rapponotti

*June 21, 2003 – November 13, 2026*

For the beautiful woman who listened to my passions, believed in me, and made my world a happier place simply by being part of it.

Every creation, every discovery, and every milestone reached carries a piece of my heart dedicated to you.

**Forever loved. Forever missed. Forever remembered.** 💜
