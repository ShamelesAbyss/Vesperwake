# Field wildlife: Mosskipper silhouette

Mosskippers now have a bespoke Canvas silhouette: a bent leaf mantle, two
low planted feet and a pale eye. The recorded floor cell anchors the artwork.
When fleeing, the eye faces away from the player's current position. The
artwork does not choose a location, modify terrain, create a path, change
any wildlife rules, or substitute for the Glassback strike indicator.

The opt-in Android debug scenario `mosskipperCanvas` uses a detached bitmap
to check both orientations, palette samples, footprint bounds, Canvas
state restoration, and rejection of invalid drawing coordinates. Its
test package has to pass native execution before anyone describes the
result as actual Android evidence. It does not offer gameplay footage.

## Grounded glides without extra wildlife sampling

The renderer may ease a Mosskipper's horizontal position for seven
simulation ticks. It does so only between two authoritative, regularly
spaced sightings of the same animal on adjacent columns of the same
Moss floor. Tile coordinates, elevation and creature behavior remain
authoritative. Glassbacks are not eased, so strike warnings remain
aligned to the simulated animal. Larger jumps and invalid, short, long,
edited, missing, replaced or untrusted samples snap instead. No route
between unsampled states is asserted.

Production uses the existing 12-tick wildlife snapshot and verified
producer identity. It does not add wildlife or terrain reads. Irregular
refreshes remain authoritative but cannot start a glide. Pane, modal and
foreground lifecycle changes clear visual history. The rendered terrain
revision also fences passive moss regrowth between scheduled samples.
Android's disabled-animations
setting also disables this decorative motion. No save data changes.

The host test saw 295 eligible adjacent glides across 195 scheduled
samples and 2,304 fixed ticks in three real seeded worlds. A dense
fixture, blocked cell, edited epoch, duplicate and changed identity,
missing sample, stale/counterfeit cache, and reduced-motion controls
separately test refusal and reset. This is not Android frame timing.

[Open the Mosskipper field study](evidence/genesis/mosskipper-field-study.svg).
This portable illustration uses the painter's traced source geometry and
palette in both directions. It was independently rasterized to review
bounds and eye samples; it is a developer art study, not a photo or an
Android gameplay capture.
