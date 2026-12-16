# Changelog

### Survey trailmarks (development)

- Mark safe footing, see the mark as a field flag, and remove it through Survey. The nearest reachable mark gets a flat walking hint within 16 tiles. Eight marks are kept per Field session; they are not part of world saves. A blocked, missing, or too-distant path never produces a direction.

## Unreleased · Ember Survey
- Seeded coordinate-based terrain and fixed-tick movement, collision, excavation, placement, inventory, and checked saves.
- Fieldwork crafting: press stone from earth and kindle additional lumen with moss, stone and an existing crystal.
- Seeded regional weather and a four-minute day cycle; rain regrows exposed harvested moss. Save v2 reads v1 worlds, starting their weather clock at dawn.
- Original Saltglass Surveyor art, clustered sky and seeded material marks; local Mosskippers and nocturnal Glassbacks; real cave/lumen landmarks.
- Hinge-aware AndroidX safe-pane policy with adaptive controls and optional local diagnostics for frame callback pacing, thermal status and advertised Vulkan support. Physical fold testing pending.
- Opt-in Glass Dusk sounds generated on-device, with bounded audio focus and three short cues.
- Hold-to-mine material hardness and a craftable Mossbound Pick. Tools survive save v3; prior worlds load with the starter tool.
- Lumen light travels through air and around openings, blocked by solid rock. Lanternfen and Vitrial Steppe differ in rain likelihood and moss recovery, not just color.
- Optional Survey guide follows real actions; nocturnal Glassbacks can telegraph fixed strikes, which the player can dodge or stagger with Guard. Exhaustion is temporary, with no item loss.
- Save recovery validates primary and legacy backup files before choosing one; ambiguous or corrupt originals remain read-only and are never overwritten.
- Native Android viewport, local atomic persistence, adaptive screen bounds, and original procedural visuals.
- First GitHub Actions compile, test, emulator smoke, and development artifact pipeline.
