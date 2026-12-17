# Field Pack and Workshop

The floating combat and movement controls and the dock have the same layout. Open **Craft → Field Pack**, or hold an existing hotbar item. Short presses still select the original hotbar material. The pack shows carried materials and the actual crafted tool separately. It is not a new save system or a simulated grid of gear slots.

Open **Workshop** from the pack for real held/required amounts, exact recipe outputs and meaningful missing, full or already-owned states. Available recipe actions invoke the existing world-worker crafting path, which independently rechecks ingredients. Fieldwork remains the path to terrain-related actions and encounters.

Host tests verify inventories and actual transactions, including overflow/cap cases, and confirm identical save bytes before and after inspection. Android qualification separately opens the actual pack and workshop, verifies insufficient recipes are disabled, and requires a real hotbar hold without changing selection. No hard claims about physical Fold behavior until independently tested.