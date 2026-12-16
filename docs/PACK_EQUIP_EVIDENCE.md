# Pack equipment and Windward Apron

The explicit Field Pack picker uses the same Mine and four building
materials already present in the hotbar. It neither crafts nor consumes
anything. Mine remains available without the Mossbound Pick. When stock
runs out, the selected material is still selected and its held count reads
zero; world placement remains subject to the simulation's live checks.
There is no automatic equipment switch or new persistence format.

The host suite covers 480 option projections, the real removal and
placement of Moss in a controlled starting world, legal depletion, and
byte-neutral inspection of both stocked and depleted saves. Maxes in the
fixture are test bounds, not quantities collected by a player. The
Android `packEquip` scenario enters the actual modal using native
controls, cancels one staged equip, then confirms Moss and checks that
the world clock and input remained paused through the dialog sequence.
The instrumentation has not been executed on a device.

The Windward Apron adds a stationary matte footprint at some existing
Windglass Tufts in the Vitrial Steppe. It stays inside the same surface
tile, mirrors with the parent silhouette, adds no extra draw call,
does not reveal ore and is not an interactable. The geometry check
measured the same 0.015147 square tiles for both orientations. This is
a polygon calculation, not a screenshot or a GPU measurement. The
`windwardApron` native scenario checks the painted matte footprint,
reflected direction, and skip outside supported tile scales.
