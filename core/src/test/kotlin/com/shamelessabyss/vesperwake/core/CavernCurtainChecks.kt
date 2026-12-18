// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

fun main() {
    var roofs = 0
    var curtains = 0
    var overlap = 0
    for (seed in longArrayOf(8L, 42L, -77L)) {
        val world = Sandbox.begin(seed)
        for (border in -128..128 step 16) {
            val wide = checkNotNull(StrataWindow().sample(world, border - 6, 16))
            val narrow = checkNotNull(StrataWindow().sample(world, border - 2, 7))
            for (column in narrow.first until narrow.first + narrow.columns) {
                val elevation = narrow.elevation(column - narrow.first)
                val alternate = wide.elevation(column - wide.first)
                check(elevation == alternate)
                for (y in elevation + 7..elevation + 46) {
                    val air = world.tile(column, y) == Tile.AIR
                    val roof = world.tile(column, y - 1) != Tile.AIR
                    val a = CavernCurtain.style(column, y, elevation, air, roof)
                    check(a == CavernCurtain.style(column, y, alternate, air, roof))
                    overlap++
                    if (air && roof && y - elevation in 9..44) roofs++
                    else check(a == 0)
                    if (a == 0) continue
                    curtains++
                    val x = CavernCurtain.center(a)
                    val w = CavernCurtain.halfWidth(a)
                    val tip = x + CavernCurtain.bias(a)
                    check(x - w > 0f && x + w < 1f && tip in 0f..1f)
                    check(x + w * .86f + .046f < 1f)
                    check(CavernCurtain.length(a) in .35f..0.80f)
                }
            }
        }
    }
    check(roofs >= 50 && curtains >= 15)
    check(curtains * 100 / roofs in 12..36) { "Curtains must stay sparse: $curtains/$roofs" }
    check(CavernCurtain.style(Int.MIN_VALUE, Int.MAX_VALUE, Int.MIN_VALUE, true, true) == 0)
    check(CavernCurtain.style(Int.MAX_VALUE, Int.MIN_VALUE, Int.MAX_VALUE, true, true) == 0)
    println("CAVERN_CURTAIN_PASS: $curtains backdrops on $roofs roofs; $overlap overlapping checked cells")
}
