// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation

/** Branch only from Sporelight's paid lamp. Every skill press, prune,
 * lamp move and dormant tick runs in Rust, without opening a player slot. */
internal object VelvetdeepJourney {
    fun verify(runner: Instrumentation, litBytes: ByteArray): String {
        var rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val original = litBytes.copyOf()
            val pose = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            val ore = IntArray(4)
            val reply = IntArray(28)
            var sid = 0L
            fun page(n: Int) = IntArray(28).also {
                val query = if (n == 0) 0x574c4431 else RootsPanel.QUERY
                check(rt.waterRoad(sid, n, 0, query, it) == 0)
                if (n == 0) check(it[0] == query && it[14] == 0)
            }
            fun step(axis: Double = 0.0, jump: Boolean = false) =
                check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
            fun save() = checkNotNull(rt.worldEncode())
            fun open(bytes: ByteArray) {
                sid = rt.worldDecode(bytes)
                check(sid > 0 && bytes.contentEquals(save()))
                check(rt.worldReadSnapshot(pose, stock, meta) == 0)
            }
            fun cast() = rt.waterRoad(sid, page(0)[10], 263, 65536 - 100, reply)
            fun use(verb: Int) {
                val p = page(1)
                check(verb in p.slice(3..6) && rt.waterRoad(sid, p[1], verb, 0, reply) == 1)
                check(rt.waterRoad(sid, p[1], verb, 0, reply) == 0)
            }
            var cold = 0
            fun reopen(bytes: ByteArray) {
                runner.runOnMainSync { rt.close() }
                rt = EidolithNativeRuntime()
                check(rt.start())
                open(bytes)
                cold++
            }
            fun inventory(moss: Int, lumen: Int) {
                check(rt.worldReadSnapshot(pose, stock, meta) == 0 && rt.worldMineralState(ore))
                check(stock.contentEquals(intArrayOf(0, moss, 16, 8, lumen, 0)))
                check(ore.contentEquals(intArrayOf(1, 0, 1, 0)))
            }
            fun canopy(side: Int, active: Boolean) {
                val page = page(Chandelier.PAGE)
                val expected = if (side == 0) List(13) { 0 } else listOf(
                    0x56454c31, -19, 44, side, -19 + side * 5, 34, 36, -19 - side, 43, 1, 15,
                    (meta[0] % 240).toInt(), if (active) 1 else 0
                )
                check(page.slice(15..27) == expected) {
                    "Velvetdeep at ${pose.contentToString()} tick ${meta[0]} expected $expected got ${page.contentToString()}"
                }
            }
            fun walk(column: Int) {
                repeat(90) {
                    val dx = column + .5 - pose[0]
                    step((dx / .11).coerceIn(-1.0, 1.0))
                    if (pose[0] == column + .5 && meta[2] and 1L != 0L) return
                }
                error("Blocked before Velvetdeep column $column at ${pose.contentToString()}")
            }
            fun takeLamp() {
                repeat(64) {
                    step()
                    when (val result = rt.worldWorkMine(sid, meta[0], -18, 43)) {
                        2 -> Unit
                        3 -> return
                        else -> error("Unexpected lamp cut result $result")
                    }
                }
                error("Velvetdeep lamp still in place")
            }
            // The unequipped starter skill has no focus meter. Exhaust its
            // 120 focus with three 40-point casts, then ask every tick.
            fun fourth(at: Int, leave: Boolean = false) {
                check(rt.worldReadSnapshot(pose, stock, meta) == 0)
                val items = stock.copyOf()
                val gear = page(5)
                check(gear[21] == 0)
                for (age in 0..at) {
                    if (leave) canopy(-1, age <= 10)
                    check(cast() == if (age < 3 || age == at) 1 else 0) {
                        "Velvetdeep fourth cast expected +$at, mismatch at +$age"
                    }
                    check(cast() == 0)
                    step(if (leave && age == 10) -1.0 else 0.0)
                }
                check(rt.worldReadSnapshot(pose, stock, meta) == 0 && items.contentEquals(stock))
                val after = page(5)
                check(gear[8] == after[8] && gear[11] == after[11])
            }

            open(litBytes)
            inventory(1, 0)
            check(rt.worldTile(-18, 43) == 4)
            canopy(-1, true)
            check(save().contentEquals(original))
            step(jump = true)
            check(meta[2] and 1L == 0L)
            canopy(-1, false)
            repeat(40) { step() }
            check(meta[2] and 1L != 0L)
            canopy(-1, true)

            // Reclaim the actual lamp. A cold world on the opposite bank
            // must grow east over the intact geological Lumen at -14.
            takeLamp()
            inventory(1, 1)
            canopy(0, false)
            val dark = save()
            fourth(40)
            open(dark)
            step()
            check(rt.worldPlace(sid, meta[0], -20, 43, 4) == 0 && rt.worldTile(-14, 44) == 4)
            val reflected = save()
            for (side in intArrayOf(-1, 1)) {
                reopen(if (side < 0) litBytes else reflected)
                inventory(1, 0)
                canopy(side, true)
                for (offset in 0..6) {
                    walk(-19 + offset * side)
                    canopy(side, offset < 6)
                }
                val beyond = save()
                fourth(40)
                open(beyond)
                walk(-19 + 5 * side)
                canopy(side, true)
                fourth(20)
            }

            // Cross the rim exactly as phase 239 wraps. Ten sheltered
            // ticks plus twenty ordinary ticks buy a fourth cast.
            open(litBytes)
            repeat(50) { step(-1.0) }
            check(pose[0] in -23.91..-23.89 && meta[0] % 240 == 229L)
            fourth(30, leave = true)
            check(pose[0] in -24.02..-24.0)
            inventory(1, 0)

            // Pruning pays the ordinary one-time drop. A healthy regrown
            // shoot is still harvestable, but it is no longer a wild host.
            open(litBytes)
            use(131)
            canopy(0, false)
            inventory(3, 1)
            reopen(save())
            inventory(3, 1)
            check(rt.worldTile(-18, 43) == 4 && page(1)[17] == 1)
            canopy(0, false)
            val pruned = save()
            fourth(40)
            open(pruned)
            repeat(15) { step(-1.0) }
            repeat(32 * 60 + 30) { step() }
            repeat(15) { step(1.0) }
            check(page(1).slice(15..20) == listOf(-19, 44, 2, 15, 3, 3))
            canopy(0, false)
            val regrown = save()
            fourth(40)
            open(regrown)
            use(131)
            inventory(5, 1)
            canopy(0, false)

            open(litBytes)
            use(124)
            check(page(1)[19] == 2)
            canopy(0, false)
            open(litBytes)
            inventory(1, 0)
            canopy(-1, true)
            check(cold == 3 && original.contentEquals(litBytes) && save().contentEquals(original))
            return "VELVETDEEP_JNI_PASS seed=142 host=-19,44 lamps=-18,-20 span=6 sides=2 " +
                "focus=20,30,40 jump=1 prune=1 regrow=1 cold=$cold restore=1\n" +
                LoomwoodJourney.verify(runner, litBytes, reflected, dark, pruned)
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
