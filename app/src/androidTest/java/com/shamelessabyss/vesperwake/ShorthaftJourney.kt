// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.hypot

/** Every attempt starts from the same purchased, crafted and equipped
 * Longpoint spear. No patrol, countdown or combat state is injected. */
internal object ShorthaftJourney {
    private enum class Trial(val advance: Int = 14, val retreat: Int = 0, val paid: Boolean = false) {
        RIGHT(paid = true), LEFT(paid = true), TURN(retreat = 3, paid = true),
        SPOILED(retreat = 5), TIP(5), EARLY(8), OBLIQUE, GUARD, FLANK, JUMP
    }

    fun verify(rt: EidolithNativeRuntime, spear: ByteArray): String {
        val pose = DoubleArray(3)
        val meta = LongArray(4)
        val stock = IntArray(6)
        val words = IntArray(640)
        val reply = IntArray(28)
        var sid = 0L
        fun page(id: Int) = IntArray(28).also {
            check(rt.waterRoad(sid, id, 0, RootsPanel.QUERY, it) == 0)
        }
        fun field() = IntArray(28).also {
            check(rt.waterRoad(sid, 0, 0, 0x574c4431, it) == 0 && it[14] == 0)
        }
        fun act(verb: Int, aim: Int) = rt.waterRoad(sid, field()[10], verb, aim, reply)
        fun frame() = checkNotNull(LeviathanScene.decode(words, rt.readLeviathanFrame(words), field()))
        fun step(axis: Double = 0.0, jump: Boolean = false) {
            check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
        }
        fun open(bytes: ByteArray) {
            sid = rt.worldDecode(bytes)
            check(sid > 0 && rt.worldReadSnapshot(pose, stock, meta) == 0)
            val kit = page(5)
            check(kit[17] == 1 && kit[21] == 1 && kit[7] == 100 && page(1)[8] == 10)
            check(stock[2] == 2 && stock[3] == 0 && page(96)[25] == 0)
        }
        for (trial in Trial.entries) {
            open(spear)
            val side = if (trial == Trial.LEFT) -1 else 1
            val facing = if (trial == Trial.FLANK) -side else side
            val start = meta[0]
            check(act(258, 65536 - 100) == 1) // Wake both hunters with an upward miss.
            repeat(10) { step() }
            repeat(trial.advance) { step(side.toDouble(), trial == Trial.JUMP && it == trial.advance - 1) }
            repeat(trial.retreat) { step(-side.toDouble()) }
            if (trial == Trial.GUARD) check(act(262, 0) == 1 && page(96)[17] == 24)
            val tick = 10 + trial.advance + trial.retreat
            check(meta[0] == start + tick && (meta[2] and 1L != 0L) == (trial != Trial.JUMP))
            val lead = if (side > 0) 0 else 1
            val before = frame()
            val hunter = checkNotNull(before.patrol(lead))
            val other = checkNotNull(before.patrol(1 - lead))
            check(before.recovery == 0 && before.riposte == 0 && before.contacts == 0 && words[1] == 0)
            check(hunter.hp == 40 && hunter.state == if (trial == Trial.SPOILED) 9 else 7)
            check(other.hp == 40 && other.state == 6 && (other.x - pose[0]) * side < 0)
            val d = hypot(hunter.x - pose[0], hunter.y - pose[1])
            check((hunter.x - pose[0]) * side > 0 && (d in 1.25..<3.0) == (trial != Trial.TIP))
            val aim = (100 * facing shl 16) or if (trial == Trial.OBLIQUE) 30 else 6
            check(act(258, aim) == 1)
            val hit = frame()
            check(hit.contacts == 1 && hit.blocks == 0 && hit.riposte == 0 && hit.recovery == 10)
            val front = checkNotNull(hit.patrol(lead))
            val flank = checkNotNull(hit.patrol(1 - lead))
            val hp = when (trial) {
                Trial.FLANK -> 40
                Trial.TIP -> 4
                Trial.JUMP -> 17
                else -> 20
            }
            val stopped = trial.paid || trial == Trial.TIP || trial == Trial.SPOILED
            check(front.hp == hp && front.state == if (stopped) 9 else 7) { "$trial failed at contact" }
            check(flank.hp == (if (trial == Trial.FLANK) 20 else 40) && flank.state == other.state)
            check(flank.x == other.x && flank.y == other.y)
            val save = if (trial.paid) checkNotNull(rt.worldEncode()) else null
            check(act(258, aim) == 0)

            // The same ordinary hit still permits a hostile bolt on 30 or 42.
            // Observe the whole danger window, including the exact expiry tick.
            var firstBolt = 0
            val slots = mutableSetOf<TrailPose>()
            for (now in tick..44) {
                if (now > tick) step()
                val live = frame()
                val left = (10 - (now - tick)).coerceAtLeast(0)
                check(live.contacts == 1 && live.recovery == left)
                val action = page(96)
                check(action[26] == 0 && action[27] == 0 && action[25] == if (trial.paid) side * left else 0) {
                    "$trial receipt at $now was ${action[25]}"
                }
                val gear = page(5)
                val kit = RootsPanel(0, gear, IntArray(0), IntArray(0), worn = gear[17],
                    guarding = action[17], castX = action[25], castY = action[26], castWord = action[27])
                val grounded = meta[2] and 1L != 0L
                val base = TrailPose.choose(kit, grounded, false, now == tick, meta[0], true, live, field())
                val poseNow = Shorthaft.stance(base, kit.worn.hasKit(1), grounded, true, live, kit)
                if (trial.paid && left > 0) {
                    check(poseNow.shorthaft && (left != 10 || poseNow == TrailPose.SHORT_0))
                    slots.add(poseNow)
                } else check(poseNow == base && !poseNow.shorthaft)
                if (words[1] > 0 && firstBolt == 0) {
                    check(words[1] == 1 && (words[8] ushr 16 and 255) == 1)
                    firstBolt = now
                }
            }
            check(firstBolt == when {
                stopped -> 0
                trial == Trial.EARLY -> 30
                else -> 42
            }) { "$trial released at $firstBolt" }
            if (trial.paid || trial == Trial.OBLIQUE) {
                repeat(70 - 44) { step() }
                check(page(5)[7] == if (trial.paid) 100 else 98)
            }
            if (save != null) {
                check(slots.size == 6)
                open(save)
                check(save.contentEquals(rt.worldEncode()))
                check(rt.readLeviathanFrame(words) == 8 && words[1] == 0 && words[3] == 0 &&
                    (words[5] ushr 8 and 65535) == 0)
            }
        }
        return "SHORTHAFT_JNI_PASS seed=142 side=10,-10 hit=40,20 recovery=10 bolts=0,30,42 hp=100,98 reopen=1"
    }
}
