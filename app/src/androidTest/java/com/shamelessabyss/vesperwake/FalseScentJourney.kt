// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.util.UUID
import kotlin.math.abs

/** Earn two Lumen from the western quarry. A cold reopen keeps the spent
 * moss but clears the brew. Compare the exact same leap with a live cup,
 * then stand still to prove the bolt still hits its original target. */
internal object FalseScentJourney {
    fun verify(rt: EidolithNativeRuntime): String {
        val id = UUID(0x1a1a1a1a1a1a1a1aL, 0x1a1a1a1a1a1a1a1aL)
        val pos = DoubleArray(3)
        val meta = LongArray(4)
        val stock = IntArray(6)
        val out = IntArray(28)
        val words = IntArray(640)
        var sid = 0L
        fun open(bytes: ByteArray) {
            sid = rt.worldDecode(bytes)
            check(sid > 0 && bytes.contentEquals(rt.worldEncode()))
            check(rt.worldReadSnapshot(pos, stock, meta) == 0)
        }
        fun save() = checkNotNull(rt.worldEncode())
        fun step(axis: Double = 0.0, jump: Boolean = false) =
            check(rt.worldStepTick(axis, jump, pos, meta) >= 0)
        fun page(n: Int) = IntArray(28).also {
            check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
        }
        fun wild() = IntArray(28).also {
            check(rt.waterRoad(sid, 0, 0, 0x574c4431, it) == 0)
            check(it[0] == 0x574c4431 && it[24] == 3 && it[22] and 1 == 0 && it[12] == 0 && it[14] == 0)
        }
        fun dig(x: Int, y: Int) {
            repeat(32) {
                step()
                when (val code = rt.worldWorkMine(sid, meta[0], x, y)) {
                    2 -> Unit
                    3 -> return
                    else -> error("False scent: mine $x,$y returned $code")
                }
            }
            error("False scent: unable to mine $x,$y")
        }

        open(checkNotNull(rt.forgeBirth(541L, id, 0, 1, null, IntArray(24), 3)))
        repeat(30) { step() }
        check(stock.all { it == 0 })
        for (x in 68 downTo 66) for (y in -18..(if (x == 66) -16 else -15)) dig(x, y)
        val light = wild()
        check(light[26] == 94 && rt.waterRoad(sid, light[10], 94, 5, out) == 1)
        dig(70, -19)
        check(rt.worldCraft(1, 1))
        open(save())
        check(stock.contentEquals(intArrayOf(0, 2, 2, 3, 2, 0)))
        repeat(182) { step(((89.5 - pos[0]) / .11).coerceIn(-1.0, 1.0)) }
        check(abs(pos[0] - 89.5) < .03 && abs(pos[1] + .72 + 20) < .03)
        for (post in intArrayOf(88, 90)) {
            step()
            check(rt.worldPlace(sid, meta[0], post, -21, 4) == 0)
        }
        val garden = save()
        fun trial(cold: Boolean, leap: Boolean): Int {
            open(garden)
            val brew = wild()
            check(brew[26] == 98 && brew[16] == 0)
            check(rt.waterRoad(sid, brew[10], 98, 5, out) == 1)
            check(wild()[16] == 98)
            if (cold) open(save())
            check(rt.worldReadSnapshot(pos, stock, meta) == 0)
            check(stock.contentEquals(intArrayOf(0, 1, 2, 3, 0, 0)))
            check(rt.waterRoad(sid, wild()[10], 98, 5, out) == 0)
            for (post in intArrayOf(88, 90)) dig(post, -21)
            repeat(660) { step() }
            check(rt.worldReadSnapshot(pos, stock, meta) == 0)
            check(stock.contentEquals(intArrayOf(0, 1, 2, 3, 2, 0)))
            val bed = page(100)
            check(bed[0] == 0x43524231 && bed[1] == 2 && (0 until bed[3]).any {
                val at = 4 + 3 * it
                bed[at] == 89 && bed[at + 1] == -20 && bed[at + 2] >= 8
            })
            val p = wild()
            check(p[16] == if (cold) 0 else 98)
            check(BlightFlora.ripeVine(bed) && BlightFlora.wax(p) == !cold) {
                "Wax cue cold=$cold field=${p.contentToString()} bed=${bed.contentToString()}"
            }
            check(rt.waterRoad(sid, p[10], 258, 65536 - 100, out) == 1)
            var impact = 0
            var warnings = 0
            var rise = 0
            val start = meta[0]
            for (tick in 1..99) {
                if (tick <= 17) check(rt.waterRoad(sid, meta[0].toInt(), 264, 1, out) == 1)
                val axis = if (leap && tick in 48..67) 1.0 else 0.0
                step(axis, leap && tick == 44)
                check(meta[0] == start + tick)
                if (tick == 17) check(page(96)[16] == 2)
                if (tick <= 47) {
                    val n = rt.readLeviathanFrame(words)
                    val hunter = checkNotNull(LeviathanScene.decode(words, n, wild())?.patrol(0))
                    check(hunter.count == 2 && hunter.hostile && hunter.species == 27)
                    when {
                        tick < 17 -> check(hunter.state == 6)
                        tick < 47 -> {
                            check(hunter.state == 7)
                            warnings++
                        }
                        else -> {
                            check(hunter.state == 8 && words[1] == 1 && words[8] ushr 16 and 255 == 1)
                            check(words[9] / 64.0 == hunter.x && words[11] < 0)
                            check(if (leap) pos[1] < -21.6 else abs(pos[1] + 20.72) < .03)
                            rise = words[12]
                        }
                    }
                    if (tick < 47) check(words[1] == 0)
                }
                if (tick == 67 && leap) check(abs(pos[0] - 91.7) < .03)
                if (impact == 0 && page(3)[7] < 100) impact = tick
            }
            val life = page(3)[7]
            val decoy = leap && !cold
            check(warnings == 30 && life == (if (decoy) 100 else 98) &&
                (if (decoy) impact == 0 else impact > 47)) {
                "False scent cold=$cold leap=$leap vy=$rise hit=$impact hp=$life"
            }
            check(rt.worldReadSnapshot(pos, stock, meta) == 0)
            check(stock.contentEquals(intArrayOf(0, 1, 2, 3, 2, 0)))
            return rise
        }
        val tracked = trial(cold = true, leap = true)
        val still = trial(cold = false, leap = false)
        val escaped = trial(cold = false, leap = true)
        check(tracked < escaped && escaped == still)
        return "FALSE_SCENT_JNI_PASS seed=541 vine=89,-20 paid=1 actor=27 warning=30 fire=47 leap=44 cold=98 still=98 live=100 chime=0"
    }
}
