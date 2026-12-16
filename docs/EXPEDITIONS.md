# Independent expeditions

**Survey → Manage → Worlds** shows the original world plus three new slots. The original keeps its exact legacy filename and is never re-seeded. A new slot accepts an exact signed 64-bit decimal seed or a random seed you can view and copy. Earth/stone edits, player position, inventory, and the world clock remain independent.

World file names are fixed and do not come from editable text. One shared simulation and storage lane serializes loads and saves. A Field holds its own immutable slot and never writes to whichever slot happens to be highlighted later. New creation exclusively reserves a scratch file, syncs bytes, and publishes by a no-replace hard link inside the app-private directory. If an Android filesystem rejects links or an interruption leaves evidence, nothing falls back to overwrite. Damaged, read-only, backup and interrupted states are visible and keep every candidate byte intact.

Host qualification covers exact signed limits, v1–v3 decoding, creation of three independent files, no-replace output and preservation of original and damaged bytes. App and instrumentation compiled separately against Android API 35. Android filesystem placement and the full native slot-picker interaction still need hosted or physical validation.
