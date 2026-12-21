# Lantern Supper

Grow your own bait, bring back lamp oil and cook a meal by the first pool. The River QA build includes a short route to try these actions in a fresh world.

## Start in the firs

1. From the title screen choose **New expedition** in an empty slot. Scroll down past **Spring Hollow** and tap **Lantern Supper**. The form returns to the top. Check seed **12** and **Overdrive** before you choose **Create**. The preset selects Tiny, Medium combat and Permanent Death off.
2. Enter the expedition. Stay where you landed. In **Grove**, choose **Branch**, **Bark cord**, **Flake** and **Make axe**. The moon fir to the right is in reach.
3. Tap **Chop** three times with a brief pause between cuts. After the trunk falls, choose **Take logs**. Look for 11 wood and one seed.
4. Choose **Plant**. Leave the shoot and four blocks above it clear. Stand beside it while it grows. A moon fir takes about 51 seconds of running game time. If you leave, come back to the grove to see it finish growing.
5. When the crown returns, choose **Prune +2 moss**. You spend one point of axe wear. The shoot starts growing again, and the 11 wood remains in your pack. A tree that has already taken an axe cut needs to finish its logging cycle before it can be pruned again.

## Reach the bank

1. Select **Market** and walk east about 13 blocks. Stop on the raised lip just before the pool. Look for **Fishing bank** and **Cast line**. If you walk past the lip, step back west. The footing must be dry and the water reachable.
2. Choose **Cast line** and stay still. The float turns amber and bobs quickly when a fish bites. You have about five seconds to choose **Reel +1 Lumen**. The catch spends one moss. Rain halves the wait from two seconds to one.
3. Cast again. At full Life select **Cook +125C** to sell a hot meal. It costs the other moss and one timber. If hurt, you can eat the catch instead for up to 60 Life at the same cost.
4. Expect **1 Lumen**, **0 moss**, **10 wood** and **1B 25C** after the sale. The Market row shows the coins and Grove shows your timber. Choose **Pause** and **Save**, wait for confirmation, then reopen the same expedition to check your pack.

If the bite window closes, cast again from dry ground. Leaving the bank, losing the water or reopening the world releases the line. Unclaimed catches cost nothing. Seeds, growing shoots, axe wear, harvested moss and completed trades survive the save.

## Life beyond the first pool

Other species grow at different rates. A mature tree that grew from a seed or an old stump offers pruning while intact. Keep two spaces free in your moss stack. **Hone** restores the edge for one timber. **Reset edge** helps when you are out of timber and your axe is spent.

A repaired cabin registered as your home can also serve as a stall. Stand at its home position to trade. When hurt and carrying at least 20 copper, you can pay the healer to recover up to 40 Life. The original spawn stall still works.

## Put timber aside before a dangerous descent

The **Timber loft** holds up to six wood at a registered Overdrive home. The spare boards sit behind the roof and floor. They stay at that site after a death or a change of home.

1. For a short route start **Moonfir Grove** in an empty River QA slot. The preset uses Tiny Overdrive seed **2047400137**. Make the axe, chop the nearby tree, take the logs and plant the seed.
2. In **Market**, sell a single log and buy two pairs of soil. You should have ten wood, four soil and 80 copper.
3. Walk two blocks east. Use **Dig**, then **Camp**. At column 294 choose **Build 6W 3S**, then **Set home**. Four wood remain.
4. At the cabin centre, open **Market** and tap **Loft** in the same row. Use **Stow 1W** to fasten a board and **Stow 3W** for the remainder. Check for four filled recesses. The other two remain empty.
5. Save and reopen, then return to **Market** and **Loft**. Take one board or as many as your inventory can hold. The number on each button shows the exact transfer. Tap **Market** to return to the stall.

Only carried wood goes into a dropped pack. Spare boards can pay for a replacement axe edge, a meal or a trade when you get home. If the cabin is damaged, repair it in Camp. If you moved your home, return and set the old cabin as home again to use its loft. A panel exposed by digging can also be lifted as an ordinary wall. There is only one board to recover.

## Repeatable checks

The Rust integration tests in [nightfall.rs](../engine/eidolith/tests/nightfall.rs) exercise two approaches on seed 12. The upper bank uses one harvest and 118 eastward ticks. The lower bank uses two harvests, saves during both growth cycles and 105 eastward ticks. Both verify the sale and inventory after a fresh decode. The separate waterline test on seeds 12 and 13 includes an injury fixture for the healing branch.

[NightFishing.kt](../app/src/androidTest/java/com/shamelessabyss/vesperwake/NightFishing.kt) is an Android test helper for the upper bank. It observes the rendered pose and screen labels, feeds touchscreen events and saves through the pause menu. Run the cold check in a new app process with the same River QA slot. The helper writes timestamped screenshots and a tab-separated trace under `files/journey`. A compiled helper alone does not establish a passing device run.

The Moonfir Grove test checks equal terrain epochs and identical Drift records after a full deposit and withdrawal. It walks away to reject a stale request, removes and repairs the roof, changes the active home and checks the saved stock. The Honey Saint test sets aside six of fourteen earned boards and uses a separate lethal damage fixture to check the eight remaining boards in the dropped pack.

The loft reuses the existing rear wall bit. RRT1 page 8 reports stored count and six occupied cells in words 9 and 10, access state in 13, home position in 15 and 16, transfer quantities in 17 and 18 and available cells in 19. Commands 132 through 135 move one in, one out, a stack in or a stack out. The other pages and the 28-word boundary are unchanged.
