# Build targets

Select a material and aim at open space. Four open corners mean that
the latest simulation snapshot found a placeable target. A cross and a
short line of text explain blocked placement, including missing stock,
body overlap, or the terrain edit limit. Moss now shows its own name in
build mode instead of Earth. The selected material stays selected when
it runs out, and no stock or terrain changes until the player presses
Use and the worker accepts the request.

The preview uses the same aim ray and placement checks as the worker.
It clears when aim ends, a menu takes control, camera peek moves away
from the surveyor, or input is reset. Mining and camp previews retain
their prior shapes. The build marks are stationary and distinguished by
shape as well as color. Their status is available in the field's
accessibility description without automatically announcing every turn.

The host fixture tests all seven placement outcomes, including canonical
restore or replacement at the edit cap. An isolated comparison to the
unmodified placement routine checked 4,056 combinations for identical
return values, terrain epochs, and encoded saves. These fixtures do not
change the save format. Android source scenarios check genuine Canvas
geometry and the aimed Moss/no-stock and modal-clearing paths. They
compiled against API 35, but haven't been run on a device or emulator.
