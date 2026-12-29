// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/** Light the real Tiny 142 shaft before breaking through to the quarry.
 * Exercise each bank from the same earned checkpoint, never a player save. */
internal object EchohoverJourney {
    fun verify(runner: Instrumentation): String = route(runner, null)

    // The separate River visit starts west of the untouched landing.
    // Leave the lamp in the pack for an actual touch on the active slot.
    fun understory(runner: Instrumentation, ready: (ByteArray) -> Unit): String = route(runner, ready)

    private fun route(runner: Instrumentation, ready: ((ByteArray) -> Unit)?): String {
        var rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val pose = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            val reply = IntArray(28)
            var sid = 0L
            fun page(n: Int) = IntArray(28).also {
                check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
            }
            fun step(axis: Double = 0.0, jump: Boolean = false) =
                check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
            fun save() = checkNotNull(rt.worldEncode())
            fun open(bytes: ByteArray) {
                sid = rt.worldDecode(bytes)
                check(sid > 0 && bytes.contentEquals(save()))
                check(rt.worldReadSnapshot(pose, stock, meta) == 0)
            }
            fun tile(x: Int, y: Int) = rt.worldTile(x, y)
            fun use(n: Int, verb: Int) {
                val p = page(n)
                check(verb in p.slice(3..6))
                check(rt.waterRoad(sid, p[1], verb, 0, reply) == 1)
            }
            fun row() = (pose[1] + .72).roundToInt()
            fun grounded() = meta[2] and 1L != 0L
            fun walk(column: Int) {
                repeat(256) {
                    val dx = column + .5 - pose[0]
                    if (abs(dx) < .01 && grounded()) return
                    step((dx / .11).coerceIn(-1.0, 1.0))
                }
                error("Echohover approach to $column blocked at ${pose.contentToString()}")
            }
            fun cut(x: Int, y: Int) {
                repeat(64) {
                    step()
                    when (val result = rt.worldWorkMine(sid, meta[0], x, y)) {
                        2 -> Unit
                        3 -> return
                        else -> error("Echohover cut $x,$y returned $result at ${meta[0]}")
                    }
                }
                error("Echohover cut did not finish at $x,$y")
            }
            fun land(y: Int) {
                repeat(120) {
                    step()
                    if (grounded() && row() == y) return
                }
                error("Echohover landing on $y blocked at ${pose.contentToString()}")
            }
            var cold = 0
            fun reopen(bytes: ByteArray) {
                runner.runOnMainSync { rt.close() }
                rt = EidolithNativeRuntime()
                check(rt.start())
                open(bytes)
                cold++
            }
            fun inventory(stone: Int, lumen: Int) {
                check(rt.worldReadSnapshot(pose, stock, meta) == 0)
                check(stock.contentEquals(intArrayOf(0, 0, 0, stone, lumen, 0))) { stock.contentToString() }
            }
            fun roost(side: Int = 0, ready: Boolean = true) {
                val p = page(126)
                val want = if (side == 0) List(13) { 0 } else listOf(
                    0x45434831, 42, 13, side, 42 - 2 * side, 12, 17, side, 42 + 2 * side, 10, 0,
                    (meta[0] % 240).toInt(), if (ready) 1 else 0
                )
                check(p.slice(15..27) == want) {
                    "Echohover at ${pose.contentToString()} tick ${meta[0]} expected $want got ${p.contentToString()}"
                }
            }

            val id = 0x5757575757575757L
            open(checkNotNull(rt.forgeBirth(142, UUID(id, id), 0, 1, null, IntArray(24), 1)))
            repeat(30) { step() }
            inventory(0, 0)
            for (verb in 120..123) use(1, verb)
            walk(48)
            repeat(page(1)[19]) {
                use(1, 124)
                repeat(15) { step() }
            }
            repeat(30) { step() }
            use(1, 125)
            walk(52)
            use(3, 163)
            use(3, 164)
            inventory(0, 1)
            val market = save()
            check(page(4)[21] == 42)
            walk(42)
            for (y in 2..12) {
                check(row() == y)
                cut(42, y)
                land(y + 1)
            }
            inventory(11, 1)
            if (ready != null) {
                cut(42, 13)
                land(17)
                walk(40)
                inventory(12, 1)
                val grove = checkNotNull(Understory.read(page(126)))
                check(row() == 17 && grove.x == 42 && grove.floor == 17 && grove.dir == 1 && !grove.lit)
                check(tile(42, 13) == 0 && tile(44, 16) == 0 && tile(43, 17) == 3)
                ready(save())
                return "UND1_APPROACH seed=142 shaft=42,13 start=40,17 stone=12 lumen=1"
            }
            val shaft = save()
            val entrances = mutableMapOf<Int, ByteArray>()
            for (side in listOf(1, -1)) {
                open(shaft)
                val lamp = 42 - 2 * side
                val ledge = 42 + 2 * side
                // Only the lamp alcove is excavated. Leave the roost roof,
                // stone plug and all three rows of the lower room intact.
                for (i in 1..2) for (y in 12 downTo 10) cut(42 - i * side, y)
                inventory(16, 2)
                check(tile(42 - side, 9) == 3 && tile(42, 13) == 3)
                for (i in 0..2) {
                    val x = 42 + i * side
                    check((14..16).all { tile(x, it) == 0 } && tile(x, 17) == 3)
                }
                roost()
                step()
                check(rt.worldPlace(sid, meta[0], lamp, 12, 4) == 0)
                inventory(16, 1)
                val lit = save()
                entrances[side] = lit
                roost(side)
                check(save().contentEquals(lit))
                cut(lamp, 12)
                inventory(16, 2)
                roost()

                reopen(lit)
                inventory(16, 1)
                check(tile(lamp, 12) == 4)
                roost(side)
                step(jump = true)
                check(!grounded())
                roost(side, false)
                land(13)
                roost(side)

                cut(42, 13)
                check(tile(42, 13) == 0)
                roost()
                land(17)
                walk(ledge)
                check(grounded() && row() == 17)
                inventory(17, 1)
                roost()
                reopen(save())
                check(abs(pose[0] - (ledge + .5)) < .01 && row() == 17)
                check(tile(lamp, 12) == 4 && tile(42, 13) == 0)
                inventory(17, 1)
                roost()
            }
            check(cold == 4)
            val echo = "ECHOHOVER_JNI_PASS seed=142 lamps=40,44 plug=42,13 landing=17 ledges=44,40 cold=$cold"

            // Revisit the paid checkpoint. Leave both ceiling blocks intact
            // until the Hero can stand inside the two-high west alcove.
            val priorLoads = cold
            open(shaft)
            for (x in 41 downTo 40) for (y in 12 downTo 11) cut(x, y)
            inventory(15, 1)
            val batch = LumenQuadBatch(2)
            fun roof(x: Int, material: Int, ticks: Int, stone: Int) {
                walk(x)
                check(grounded() && row() == 13 && tile(x, 10) == material)
                check(rt.worldReadSnapshot(pose, stock, meta) == 0)
                val upgraded = meta[2] != 0L
                check(!upgraded)
                var prior: WorkStroke? = null
                val slots = mutableSetOf<Int>()
                for (n in 1..ticks) {
                    step()
                    val tick = meta[0]
                    check(grounded() && abs(pose[0] - (x + .5)) < .01 && row() == 13)
                    val result = rt.worldWorkMine(sid, tick, x, 10)
                    check(result == if (n == ticks) 3 else 2)
                    val proof = page(121)
                    if (result == 2) {
                        check(proof.slice(0..5) == listOf(0x4d494e31, x, 10, material, n, 0))
                        check(tile(x, 10) == material)
                    } else check(proof.all { it == 0 } && tile(x, 10) == 0)
                    val work = WorkStroke.pick(prior, sid, 1, 1, tick, pose[0], x, 10,
                        result == 3, upgraded, pose[1])
                    check(work.overhead && work.live(sid, 1, 1, tick))
                    val frame = work.pose(tick)
                    check(frame.slot == if (result == 3) 323 else 320 + (n - 1) % 12 / 2)
                    slots.add(frame.slot)
                    val left = work.facesLeft(x == 40)
                    batch.clear()
                    batch.surveyor(0, 80f, 80f, 32f, left, frame)
                    check(ZenithArt.draw(batch, frame, 80f, 80f, 32f, left, work.upgraded))
                    check(batch.count == 2 && batch.dropped == 0)
                    check(batch.floats[5] == 418 * TrailSheet.V && batch.floats[21] == 418 * TrailSheet.V)
                    prior = work
                }
                check(slots == (320..325).toSet())
                inventory(stone, 2)
                val here = pose.copyOf()
                reopen(save())
                inventory(stone, 2)
                check(pose.contentEquals(here) && tile(x, 10) == 0 && page(121).all { it == 0 })
            }
            roof(40, 4, 22, 15)
            roof(41, 3, 15, 16)
            walk(42)
            roost()
            step()
            check(rt.worldPlace(sid, meta[0], 40, 12, 4) == 0)
            inventory(16, 1)
            roost(1)
            reopen(save())
            inventory(16, 1)
            check(tile(40, 10) == 0 && tile(41, 10) == 0 && tile(40, 12) == 4 && tile(42, 13) == 3)
            roost(1)
            check(cold - priorLoads == 3)
            val zenith = "\nZENITH_JNI_PASS seed=142 roof=40,10,41,10 ticks=22,15 slots=320..325 " +
                "stone=15,16 lumen=1,2,1 lamp=40,12 cold=${cold - priorLoads}"

            // Each return starts from one of the two paid lamp saves above.
            // A second lamp earns a way back through the original plug.
            val beforeBelfry = cold
            val bats = LumenQuadBatch(Belfry.LIMIT)
            fun belfry(ready: Boolean) {
                val p = page(126)
                val pair = checkNotNull(Belfry.read(p)) { p.contentToString() }
                check(pair.x == 42 && pair.lip == 13 && pair.floor == 17)
                check(pair.ready == ready && pair.phase == (meta[0] % 240).toInt())
                bats.clear()
                check(pair.draw(bats, 256f, 192f, pose[0], pose[1], 32f, true))
                check(bats.count == Belfry.LIMIT && bats.dropped == 0)
                check(bats.flags.count { it == LumenQuadBatch.TEX_SCENE } == 2)
            }
            fun ordinaryJump(axis: Double = 0.0) {
                step(axis, true)
                check(!grounded() && abs(pose[2] + .282) < 1e-6)
            }
            for (side in listOf(-1, 1)) {
                val first = entrances.getValue(side)
                open(first)
                cut(42, 13)
                land(17)
                roost()
                ordinaryJump()

                open(first)
                for (i in 1..2) for (y in 12 downTo 10) cut(42 + i * side, y)
                inventory(21, 2)
                step()
                check(rt.worldPlace(sid, meta[0], 42 + 2 * side, 12, 4) == 0)
                inventory(21, 1)
                cut(42, 13)
                land(17)
                inventory(22, 1)
                val floor = save()
                belfry(true)
                check(floor.contentEquals(save()))

                walk(42 + side)
                belfry(false)
                ordinaryJump()
                open(floor)
                step(side.toDouble())
                belfry(true)
                ordinaryJump(side.toDouble())

                // A player-built obstruction must revoke the return on reload.
                open(floor)
                step()
                check(rt.worldPlace(sid, meta[0], 42, 14, 3) == 0)
                roost()
                reopen(save())
                inventory(21, 1)
                check(tile(42, 14) == 3)
                roost()
                ordinaryJump()

                reopen(floor)
                belfry(true)
                step(jump = true)
                check(!grounded() && abs(pose[2] + .402) < 1e-6)
                roost()
                reopen(save())
                roost()
                step(jump = true)
                check(pose[2] > -.30) // No stored second launch.

                open(floor)
                step(jump = true)
                check(!grounded() && abs(pose[2] + .402) < 1e-6)
                for (n in 1..48) {
                    val clear = pose[1] + .72 < 13 && abs(pose[0] - 42.5) < .9
                    step(if (clear) side.toDouble() else 0.0)
                    if (grounded()) break
                }
                check(grounded() && row() == 13 && pose[0].toInt() == 42 + side)
                inventory(22, 1)
                reopen(save())
                check(row() == 13 && pose[0].toInt() == 42 + side)
                check(tile(42, 13) == 0 && tile(40, 12) == 4 && tile(44, 12) == 4)
                inventory(22, 1)
            }
            check(cold - beforeBelfry == 8)
            return echo + zenith + "\nBELFRY_JNI_PASS seed=142 lamps=40,44 lip=13 floor=17 " +
                "lift=402 jump=282 exits=41,43 stone=22 lumen=1 cold=${cold - beforeBelfry}" +
                "\n" + SoundingJourney.verify(runner, shaft) +
                "\n" + UnderstoryJourney.verify(runner, shaft) +
                "\n" + GoldrootJourney.verify(runner, market)
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
