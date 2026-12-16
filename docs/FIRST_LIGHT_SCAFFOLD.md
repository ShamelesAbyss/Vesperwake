# Read the next step: scaffold check

In a seed-6 expedition, the Field Journal can run an optional one-step
check. Choose Earth or Stone in the hotbar, get to solid footing, and open
**Info → Journal → Read the next step · Scaffold check**. The check
observes the current state on the simulation lane. It simulates at most
18 ticks of a jump on a disposable copy, then asks the real aim ray and
placement admission rule about one new supported tile.

A positive result is one observed jump-and-place opportunity in that
snapshot. It does not perform a jump or place anything, look for a route,
or promise a safe landing. Select a different spot or try again if the
actual build mark remains blocked. Normal placement rules still apply.

The full check runs only on request, not every frame. It does not reserve
items, change what you carry, write a save, affect your current position,
or create an extra expedition. The Journal continues pausing this world
during the check. Dismissal or changing worlds makes the old result
ineligible to appear.

The host regression starts in a genuine seed-six expedition, walks and
mines Earth, crafts one Stone, and verifies the same one-step observation
before and after reload. Independent controls exercise a different seed,
non-support selection, empty stock, airborne player, held Jump, and an
actual roof. Save bytes, terrain epoch, and game clock stay exact when
observed. Native Journal navigation is a separate Android qualification.
