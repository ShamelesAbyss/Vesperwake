// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

private fun RootsPanel.waterFlag(bit: Int) = p[10] and bit != 0
// RRT1 River bit 23 is owned by Rust. Historic wheel worlds can run
// their original works without supporting irrigated Grove cuttings.
internal val RootsPanel.bankCultivation get()=river.size==28 && river[0]==RootsPanel.QUERY &&
    river[9] in 1..4 && river[10] and (1 shl 23)!=0

private fun RootsPanel.offers(v: Int) = (3..6).any { p[it] == v }

private fun RootsPanel.toward(x: Int): String {
    val steps = x - p[17]
    return when {
        steps < 0 -> "W " + -steps
        steps > 0 -> "E $steps"
        else -> "here"
    }
}

internal fun RootsPanel.waterStatus(): String {
    val x = p[10] shr 24 // First break if one is present, otherwise the Home shaft.
    val atWorks = waterFlag(1)
    val routed = waterFlag(2048)
    val carrying = waterFlag(16384)
    val pilot = x + (p[15] - x).compareTo(0)
    return when {
        waterFlag(8192) && offers(200) -> "Fix the wheel bed with 1 earth"
        waterFlag(8192) && offers(209) -> "Bridge the cut at X $x with " +
            if (p[8] > 0) "1 wood" else "1 earth"
        waterFlag(8192) -> "Bed gap X $x   /   Stand beside it with wood or earth"
        waterFlag(131072) && routed && waterFlag(4096) -> "Clear the bore and check both floors"
        waterFlag(131072) && offers(199) -> "Clear the dam to restart the wheel"
        waterFlag(131072) -> "Clear the channel above X $x"
        (atWorks || routed) && (waterFlag(1024) || !waterFlag(524288)) -> when (p[9]) {
            2 -> "Stand by the wheel to cut the root bank"
            3 -> "Prime the mill with 1 earth by the wheel"
            4 -> "Rebuild the inlet with 1 stone by the wheel"
            else -> "Clear the upstream mouth of the leat"
        }
        (carrying || routed) && !waterFlag(8) -> "Open the gate at X ${p[15]} for Home"
        offers(206) -> "Cut toward X $pilot   /   Fit the lifted grate"
        carrying && p[17] != x -> "Carry the grate to X $x   /   ${toward(x)}"
        carrying -> "Dig down twice to floor ${p[16] + 2} at X $x"
        routed && !waterFlag(4096) -> "Home receiver   /   X $x   /   ${toward(x)}"
        routed && offers(208) -> "Recall your lamp to light the marl bed"
        routed && !waterFlag(64) -> "Float a lamp here with 1 marl and 1 earth"
        routed && offers(193) -> "Lift bright marl here or return flow to the wheel"
        routed && !waterFlag(32768) -> "Stand on floor ${p[16] + 2} at X $x to move the lamp"
        routed -> "Lift the grate to return flow to the wheel"
        bankCultivation && !waterFlag(2) && p[14]>0 && waterFlag(8) &&
            (atWorks || kotlin.math.abs(p[17].toLong()-p[15])<=7) ->
            "Wheel turning   /   Grove for seeds, Seal for marl"
        !atWorks && p[23] == 0 && p[22]<2 -> "Pale blue seam   /   Dig down twice at X ${p[21]}"
        !atWorks && p[23] == 0 -> "Knife   /   2 flint and 1 stone"
        !atWorks -> "Follow the wheel   /   ${toward(p[15])}"
        !waterFlag(8) && offers(190) -> "Open the gate to turn the wheel"
        !waterFlag(2) -> "Marl beds   /   The Regent holds the Marsh Seal"
        !waterFlag(4) -> "Fit the Marsh Seal into the gate"
        !waterFlag(8) -> "Release water to wet the clay"
        !waterFlag(256) -> "Watch the beds. Lift one bright marl."
        !waterFlag(16) -> "Sluice pick   /   Knife, 1 marl, 1 stone"
        !waterFlag(32) -> "Grate   /   1 earth   /   limits flow to 25"
        !waterFlag(64) -> "Lamp   /   1 marl and 1 earth, here or Home"
        else -> "Lift the grate to bore a drain at Home"
    }
}

internal fun RootsPanel.waterDetail(): String {
    val x = p[10] shr 24
    return when {
        waterFlag(8192) || waterFlag(131072) -> "Break   /   ${toward(x)}   /   Wood ${p[8]}"
        waterFlag(65536) -> "Home flowing   /   Bed ${p[18]}   Marl ${p[19]}"
        waterFlag(2048) -> "Home waiting   /   Tank ${p[13]}"
        waterFlag(16384) -> "Grate carried   /   Home X $x   Floor ${p[16] + 2}"
        bankCultivation && p[14]>0 && waterFlag(8) && !waterFlag(2) &&
            kotlin.math.abs(p[17].toLong()-p[15])<=7 -> "Plant downstream   /   Check Field report"
        !waterFlag(1) && p[23] == 0 -> "Flint   ${toward(p[21])}   /   ${p[22]} of 2"
        else -> "Tank ${p[13]}   Marl ${p[19]}   " +
            if (waterFlag(32)) "Metered" else "Bed ${p[18]}"
    }
}
