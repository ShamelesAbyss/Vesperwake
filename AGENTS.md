# Vesperwake contributor guide

Read [the WorldForge integration contract](docs/WORLDFORGE_INTEGRATION.md)
before changing world creation, terrain, rendering, or saves.

- Production development targets `main`. Preserve the package, release signer,
  saved expeditions and fail-closed Vulkan lifecycle.
- `integration/overdrive-continental` is the isolated experimental build.
  Its package, development signer, stress capture UI and workflow do not ship
  in the production application. Its physical-test baseline was `2394aef`.
- Future feature work should branch from the landed integration, not port
  older experimental files over it. Moonrise II content already included via
  its stacked ancestry must not be cherry-picked again.
