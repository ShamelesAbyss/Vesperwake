// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs
import kotlin.math.roundToInt

/** Take the other path out of the empty-start quarry. Both flanks are
 * real hunters. Each replay spends the same earned iron only once. */
internal object SnareJourney {
    private const val UP = 65536 - 100
    private const val EAST = 100 shl 16
    private enum class Trial(val aim: Int = EAST, val catches: Boolean = false) {
        RIGHT(catches = true), LEFT(-EAST, true), BREAK(catches = true),
        OBLIQUE(EAST or (-26 and 65535)), JUMP, LATE, GAP, WALL, MISS(UP)
    }

    fun verify(rt: EidolithNativeRuntime, quarry: ByteArray, runner: android.app.Instrumentation): String {
        val pose = DoubleArray(3)
        val meta = LongArray(4)
        val stock = IntArray(6)
        val reply = IntArray(28)
        val ore = IntArray(4)
        val words = IntArray(640)
        var sid = 0L
        fun open(bytes: ByteArray) {
            sid = rt.worldDecode(bytes)
            check(sid > 0 && bytes.contentEquals(rt.worldEncode()))
            check(rt.worldReadSnapshot(pose, stock, meta) == 0)
        }
        fun step(axis: Double = 0.0, jump: Boolean = false) =
            check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
        fun grounded() = meta[2] and 1L != 0L
        fun row() = (pose[1] + .72).roundToInt()
        fun page(n: Int) = IntArray(28).also {
            val query = if (n == 0) 0x574c4431 else RootsPanel.QUERY
            check(rt.waterRoad(sid, n, 0, query, it) == 0)
            if (n == 0) check(it[0] == query && it[14] == 0)
        }
        fun craft(n: Int, verb: Int) {
            val view = page(n)
            if (n == 5) check((3..6).any { view[it] == verb })
            check(rt.waterRoad(sid, view[1], verb, 0, reply) == 1)
        }
        fun inventory(tier: Int, flint: Int, copper: Int, iron: Int, stone: Int, timber: Int) {
            check(rt.worldReadSnapshot(pose, stock, meta) == 0 && rt.worldMineralState(ore))
            check(ore.contentEquals(intArrayOf(tier, flint, copper, iron)))
            check(stock[3] == stone && page(1)[8] == timber)
        }
        fun armed() {
            val gear = page(5)
            check(gear[21] == 15 && gear[17].hasKit(15) && gear[7] == 100)
            check(page(96).slice(25..27) == listOf(0, 0, 0))
            inventory(2, 0, 0, 0, 5, 9)
        }
        fun walk(x: Int) {
            repeat(160) {
                val dx = x + .5 - pose[0]
                if (abs(dx) < .01 && grounded()) return
                step((dx / .11).coerceIn(-1.0, 1.0))
            }
            error("Snare approach to $x blocked at ${pose.contentToString()}")
        }
        fun cut(x: Int, y: Int) {
            repeat(64) {
                step()
                when (val result = rt.worldWorkMine(sid, meta[0], x, y)) {
                    2 -> Unit
                    3 -> return
                    else -> error("Snare cut $x,$y returned $result at ${meta[0]}")
                }
            }
            error("Snare cut did not finish at $x,$y")
        }
        fun climb(y: Int) {
            step()
            step(jump = true)
            repeat(15) {
                step()
                if (pose[1] + .72 < y) {
                    check(rt.worldPlace(sid, meta[0], 42, y, 3) == 0)
                    repeat(120) {
                        step()
                        if (grounded()) {
                            check(row() == y)
                            return
                        }
                    }
                    error("No landing on step $y")
                }
            }
            error("No room for step $y")
        }

        fun surface() {
            walk(42)
            for (y in intArrayOf(15, 13, 11, 9, 7, 5, 3, 2)) climb(y)
            walk(52)
            check(row() == 2 && pose[0] == 52.5)
        }

        open(quarry)
        check(row() == 17)
        inventory(0, 2, 0, 0, 12, 12)
        check(rt.worldCraft(2, 1))
        walk(40)
        cut(38, 15)
        cut(38, 16)
        cut(37, 16)
        inventory(1, 0, 3, 0, 14, 12)
        check(rt.worldCraft(3, 1))
        walk(44)
        cut(46, 15)
        cut(46, 16)
        inventory(2, 0, 0, 2, 14, 12)
        // A separate earned branch. Mine the last copper, then spend the
        // same iron on a Windlass instead of the hook. Neither build gets
        // the other's materials or starts from an edited fixture.
        val iron = checkNotNull(rt.worldEncode())
        walk(39)
        cut(37, 15)
        inventory(2, 0, 1, 2, 15, 12)
        surface()
        inventory(2, 0, 1, 2, 7, 12)
        val rainpin = RainpinJourney.verify(runner, checkNotNull(rt.worldEncode()))

        open(iron)
        inventory(2, 0, 0, 2, 14, 12)
        craft(7, 241)
        craft(5, 212)
        craft(7, 244)
        craft(5, 212)
        craft(5, 213)
        inventory(2, 0, 0, 0, 13, 9)
        surface()
        armed()
        val earned = checkNotNull(rt.worldEncode())
        fun strike(aim: Int) = rt.waterRoad(sid, page(0)[10], 258, aim, reply)
        fun live() = checkNotNull(LeviathanScene.decode(words, rt.readLeviathanFrame(words), page(0)))
        val links = LumenQuadBatch(Snare.LIMIT + 2, 2)
        fun visual(action: IntArray, field: LeviathanScene, target: PatrolMember, holding: Boolean) {
            val gear = page(5)
            val kit = RootsPanel(0, gear, IntArray(0), IntArray(0), worn = gear[17],
                riding = action[16] == 1, crouched = action[16] == 2, guarding = action[17],
                hooked = action[20] == 1, castX = action[25], castY = action[26], castWord = action[27])
            val base = TrailPose.choose(kit, grounded(), false, false, meta[0], true, field, page(0))
            val caught = Snare.caught(kit, field, grounded())
            val rest = field.recovery
            val frame = Snare.stance(base, caught, rest)
            if (!holding) {
                check(caught == null && frame == base && !frame.snare)
                return
            }
            checkNotNull(caught)
            check(caught.slot == target.slot && caught.x == target.x && caught.y == target.y && caught.hp == target.hp)
            check(frame.snare && frame.snareStep == (15 - rest) / 3 && Snare.caught(kit, field, false) == null)

            // Slide the camera two pixels a tick. The inner ends must stay
            // pinned to the mirrored hook tip and this tick's live hunter.
            val cx = pose[0] + (15 - rest) / 16.0
            val cy = pose[1] - .25
            val sx = 320f - 2 * (15 - rest)
            val sy = 188f
            links.clear()
            Snare.line(links, frame, caught, rest, kit.castX < 0, sx, sy, 320f, 180f, cx, cy, 32f)
            val count = when (rest) {
                in 11..15 -> 21
                in 4..10 -> 18
                else -> 0
            }
            check(links.count == count && links.dropped == 0)
            if (count == 0) return
            fun center(index: Int, x: Float, y: Float) {
                val p = index * 16
                val f = links.floats
                check(abs((f[p] + f[p + 2]) * .5f - x) < .001f)
                check(abs((f[p + 1] + f[p + 3]) * .5f - y) < .001f)
            }
            val direction = if (kit.castX < 0) -1 else 1
            center(1, sx + direction * SnareArt.tipX(frame), sy + SnareArt.tipY(frame))
            center(17, 320f + ((target.x - cx) * 32).toFloat(), 180f + ((target.y - cy) * 32).toFloat())
        }
        for (trial in Trial.entries) {
            open(earned)
            armed()
            val slot = if (trial == Trial.LEFT) 1 else 0
            val side = if (slot == 0) 1 else -1
            val late = trial == Trial.LATE
            val miss = trial == Trial.WALL || trial == Trial.MISS
            check(strike(UP) == 1)
            repeat(if (late) 35 else 20) { step(jump = trial == Trial.JUMP && it == 19) }
            check(grounded() == (trial != Trial.JUMP))
            if (trial == Trial.GAP) check(rt.worldWorkMine(sid, meta[0], 54, 2) == 3)
            if (trial == Trial.WALL) check(rt.worldPlace(sid, meta[0], 54, 1, 3) == 0)
            val before = live()
            val target = checkNotNull(before.patrol(slot))
            val flank = checkNotNull(before.patrol(1 - slot))
            check(target.hp == 40 && flank.hp == 40 && before.contacts == 0)
            check(target.state == (if (late) 8 else 7) && flank.state == target.state)
            check(words[1] == if (late) 2 else 0)
            val bolts = words.slice(8 until 8 + words[1] * 6)
            check(strike(trial.aim) == 1 && strike(trial.aim) == 0)
            val release = trial == Trial.BREAK
            val saved = if (trial.catches && !release) checkNotNull(rt.worldEncode()) else null
            var drawn = 0
            for (age in 0..15) {
                if (age > 0) step(jump = release && age == 4)
                if (release && age == 4) check(!grounded())
                val field = live()
                val hunter = checkNotNull(field.patrol(slot))
                val other = checkNotNull(field.patrol(1 - slot))
                val left = 15 - age
                check(field.recovery == left && field.riposte == 0 && field.blocks == 0)
                check(field.contacts == if (miss) 0 else 1)
                val action = page(96)
                val holding = trial.catches && left > 0 && (!release || age < 4)
                val receipt = if (holding) side * (900 + 32 * slot + left) else 0
                check(action[25] == receipt && action[26] == 0 && action[27] == 0) {
                    "Snare $trial age=$age expected $receipt got ${action[25]}"
                }
                visual(action, field, hunter, holding)
                if (age == 0) {
                    check(words.slice(8 until 8 + words[1] * 6) == bolts)
                    if (!miss && !late) check(hunter.state == 9)
                }
                check(other.x == flank.x && other.y == flank.y && other.hp == flank.hp)
                check(hunter.y == target.y && hunter.species == target.species)
                if (miss) check(hunter.hp == 40) else check(hunter.hp in 1..39)
                if (trial.catches || trial == Trial.OBLIQUE || trial == Trial.GAP) check(hunter.hp == 24)
                val travel = ((target.x - hunter.x) * side * 64).roundToInt()
                val last = if (release) 3 else 10
                if (trial.catches && age in 1..last) check(travel > drawn)
                check(travel >= drawn && (age <= last || travel == drawn))
                drawn = travel
                if (trial.catches && age == 15) {
                    // The other hunter still fires from its own side.
                    check(words[1] == 1 && words[8] ushr 16 == 1 && other.state == 8)
                    check(words[9] == (flank.x * 64).roundToInt() && words[11] * side > 0)
                }
            }
            check(drawn == when {
                release -> 52
                trial.catches -> 105
                miss -> 0
                else -> 26
            }) { "Snare $trial pull=$drawn" }
            if (saved != null) {
                open(saved)
                armed()
                check(rt.readLeviathanFrame(words) == 8 && words[1] == 0 && words[3] == 0 && words[5] ushr 8 == 0)
            }
        }
        return rainpin + "\nSNARE_JNI_PASS seed=142 hook=15 iron=2,0 strike=20 side=915,-947 pull64=105,26 " +
            "hit=40,24 recovery=15 break=4 poses=5 links=21,18,0 flank_bolt=1 late_bolts=2 negatives=6 reopen=2"
    }
}
