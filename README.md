<p align="center"><img src="art/vesperwake.svg" alt="Vesperwake: a broken moon over violet geology" width="720"></p>

# Vesperwake

*The moon left memories in the stone.*

Vesperwake is an original, offline Android sandbox about making a home in a world that remembers. Below the violet ridgeline lies **lumen**: mineral light you can excavate, carry, and build back into the dark. The first expedition is **Ember Survey**, a development slice rather than the complete survival game.

## Ember Survey

- **Explore:** Walk and jump across seeded terrain, then descend through buried chambers.
- **Excavate:** Select **Mine** and tap a nearby tile. Earth and luminous crystal enter your inventory.
- **Build:** Press **Build** to cycle earth, stone, and lumen. A placed lumen crystal lights the surrounding tiles.
- **Craft:** Press earth into stone or kindle more lumen from one mined lumen, moss, and stone. Crafting never changes the inventory when materials are missing.
- **Return:** The current local slot saves after 15 seconds of play and on pause. No account, connection, microphone, or location permissions.

The display adjusts its viewport to the screen width; a physical fold/unfold session and sustained Tensor performance have **not** been qualified. The development slice uses native Android Canvas; Vulkan is a separate rendering program, not a capability of this build.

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
