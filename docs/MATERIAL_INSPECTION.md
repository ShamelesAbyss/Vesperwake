# Field Pack: inspect materials

Open **Field Pack → Inspect materials** to look up Earth, Moss, Stone, or
Lumen. All four entries remain available when their carried count is zero.
A material card shows what the current pack held when the inspector opened,
which recipe consumes or produces that material, and whether the recipe is
currently ready. Return and reopen the inspector to refresh the snapshot.

- Earth is an ingredient in Press Stone; Stone is its output.
- Stone and Moss are inputs for Kindle Lumen and Mossbound Pick.
- Kindle Lumen uses one carried Lumen and makes two. Its net gain is one,
  and the recipe cannot create a first Lumen from nothing.
- Closed or read-only panels do not equip a tool, add stock, reserve an
  ingredient, authorize a placement, or attempt to craft.

## Evidence

The host regression uses numeric recipe definitions rather than copy in
the UI. It checks all four types, missing ingredients, a full output stack,
an already-owned pick, increasing real stock, and byte-identical saves
before and after inspection. A second seed-6 fixture starts with an empty
pack, walks and mines 11 real tiles, and finishes with 4 Earth, 1 Moss,
5 Stone, and 1 Lumen. A discarded copy crafts once to independently
verify the +1 Lumen result. The original inspected world remains unchanged.

Run `gradle :core:checkSandbox` for both host checks. The native smoke
is separate from host evidence and must run on a disposable Android
emulator before native navigation is qualified. No physical device,
fold posture, visual capture, or signed APK is implied.
