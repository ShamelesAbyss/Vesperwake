# First Field Shift: Your Pack and Workshop

This guide describes the Fieldwork development branch, not a published APK.

For a suggestion based on what you’re carrying right now, open
**Info → Journal → First field shift**. It updates when reopened, never spends
stock, and does not unlock or block any actions. It does not detect ore or plot
a route. When the next step uses another screen, the note offers one shortcut
to Field Pack, Workshop, or Survey. The shortcut just opens that screen; you
still choose and confirm any action there. The suggestion changes again if you
remove your last installed lamp.

1. **Check what you're carrying.** Tap **Craft → Field Pack** or hold a
   hotbar item. A short tap selects the tool or material instead. The pack
   shows your carried materials and pick separately; looking around in it
   never spends stock. **Equip from pack** lets you choose Mine or ready
   a building material. Choose a row, then press **Equip** to confirm.
   There is no drag-and-drop bag or gear grid yet.
2. **Earn your first Stone.** Choose the pick, aim at exposed Earth, and
   hold **Use** until the block breaks. Earn two Earth, then open
   **Field Pack → Workshop** and choose **Press Stone**. Two Earth make one
   Stone. The Workshop shows the amount held and required for each recipe.
3. **Craft only what you want.** For a stackable recipe with enough stock,
   use **−**, **+**, or **Set max** to change the quantity. Nothing is consumed
   until you press **Craft**. **Ready recipes only** narrows the list when
   some recipes are unavailable; turn it off to see ingredients again.
   With a keyboard or D-pad the quantity buttons
   do not move focus to Craft when they reach their limits.
4. **Keep a short ingredient list.** In Workshop, select **Track recipe**,
   choose one recipe, and press **Apply tracking**. Reopen Field Pack to
   see what you still need. The choice lasts until the activity or world
   reloads. It never crafts or reserves stock.
5. **Bring your first Lumen home.** Kindle Lumen needs one Lumen, one Moss
   and one Stone to start. It returns two Lumen: a net gain of one. It
   cannot create your first Lumen. A lamp you install gets a squared
   fitting instead of the natural crystal shape. **Survey**
   can show its rough bearing nearby. The bearing is not a safe route,
   line-of-sight claim or detector for natural veins.
6. **Upgrade the pick when you're ready.** One Moss and two Stone make
   the Mossbound Pick. You craft it once; it replaces the starter pick
   automatically in Mine mode.

At maximum carried stock, crafting can free material space, but it does
not free space in the world's terrain-edit journal. Returning a changed
tile to its generated state can free a terrain edit. The game rejects
a blocked action without spending ingredients or banking mining progress.

Technical evidence: [Field Pack](FIELD_PACK.md), [batch crafting and
first ore](FIELDWORK_BATCH_PROOF.md), and [installed light and
recovery](RETURNING_LIGHT_AND_RECOVERY.md).

[First Light Below](FIRST_LIGHT_BELOW.md) is a repeatable host test on optional
seed 6, not a promise that other seeds expose ore in the same place.
