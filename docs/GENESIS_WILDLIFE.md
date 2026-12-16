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
