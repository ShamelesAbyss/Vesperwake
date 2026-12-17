# Cartographer’s Seal
## A pocket recipe for the Living World preview

Journal → **Survey table** now exposes a selectable local preview seal.
You can enter another seal to display its 48 sampled columns in that
same debug panel. It does not read the clipboard on its own, replace this
expedition, start a new world, change a save, or persist the selection.
The ordinary game continues using its existing world generator. A large
preview footprint still plots only 48 bounded samples, not every tile.

Version 1 is a short canonical ASCII description, not executable content:

```text
vw1|size|seed|descriptor-version|blueprint-version|gallery-or-none|anomaly-mode|anomaly-version|plan-version|crc32
```

Size has its documented storage key. The seed is signed 64-bit decimal
with no aliases or hidden text. The original text-seed preview is
represented by its already-derived number. State/version fields must
match supported preview implementations. The trailing eight lowercase
hexadecimal CRC32 digits are a copy-error check, never proof of identity,
permissions, or source authenticity.

The code preserves optional gallery settings for the recipe, even
where the 48-column surface chart does not draw those caves. It does not
claim that sampled geometry is a walkable route or a physical result.
An unsupported, oversized, ambiguous or mistyped code leaves the earlier
preview unchanged. You can see and select the currently applied seal
after a successful change.

On the host, 144 supported plans with all six sizes, both Int64 endpoint
seeds, three anomaly modes and optional galleries round-tripped. The
checker compared 1,296 real sampled cells/chunk entries, including
footprint edges, as well as independent malformed, tampered and
wrong-version cases. A separate test preserved the original 48-column
chart and opened a different exact preview without changing its source.
The native panel test package compiled; Android runtime remains unrun
for this checkpoint.
