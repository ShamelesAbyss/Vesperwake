// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import kotlin.math.abs
import kotlin.math.roundToInt

/** Open First Light Below from the earned Tiny 142 shaft, then cut a
 * step on either side of the same landing. Never touch a player slot. */
internal object SoundingJourney {
    fun verify(runner: Instrumentation, shaft: ByteArray): String {
        var rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val pose = DoubleArray(3)
            val stock = IntArray(6)
            val ore = IntArray(4)
            val meta = LongArray(4)
            val batch = LumenQuadBatch(2)
            var sid = 0L
            var cold = 0
            fun save() = checkNotNull(rt.worldEncode())
            fun open(bytes: ByteArray) {
                sid = rt.worldDecode(bytes)
                check(sid > 0 && bytes.contentEquals(save()))
                check(rt.worldReadSnapshot(pose, stock, meta) == 0)
            }
            fun reopen() {
                val bytes = save()
                val here = pose.copyOf()
                runner.runOnMainSync { rt.close() }
                rt = EidolithNativeRuntime()
                check(rt.start())
                open(bytes)
                check(pose.contentEquals(here))
                cold++
            }
            fun inventory(stone: Int) {
                check(rt.worldReadSnapshot(pose, stock, meta) == 0)
                check(stock.contentEquals(intArrayOf(0, 0, 0, stone, 1, 0)))
                check(rt.worldMineralState(ore) && ore.contentEquals(intArrayOf(0, 2, 0, 0)))
            }
            fun sites() = checkNotNull(SitePage().sample(sid, meta[0]) {
                rt.waterRoad(sid, SitePage.PAGE, 0, RootsPanel.QUERY, it) == 0
            })
            fun step(axis: Double = 0.0) = check(rt.worldStepTick(axis, false, pose, meta) >= 0)
            fun onFloor(y: Int) = meta[2] and 1L != 0L && (pose[1] + .72).roundToInt() == y
            fun descend(x: Int, y: Int, impact: WorkStroke? = null) {
                repeat(60) {
                    val dx = x + .5 - pose[0]
                    val before = pose[1]
                    step((dx / .11).coerceIn(-1.0, 1.0))
                    if (it == 0 && impact != null) {
                        check(pose[1] > before && meta[2] and 1L == 0L)
                        check(impact.pose(meta[0]) == TrailPose.SOUND_3)
                        check(!impact.footing(false, meta[0], pose[0], pose[1]))
                    }
                    if (onFloor(y) && abs(pose[0] - (x + .5)) < .01) return
                }
                error("Sounding missed $x,$y at ${pose.contentToString()}")
            }
            fun cut(x: Int, y: Int): WorkStroke {
                check(rt.worldTile(x, y) == 3)
                check(rt.worldReadSnapshot(pose, stock, meta) == 0)
                val upgraded = meta[2] != 0L
                check(!upgraded)
                val proof = IntArray(28)
                var prior: WorkStroke? = null
                val phases = mutableSetOf<Int>()
                for (n in 1..15) {
                    step()
                    val tick = meta[0]
                    val supported = onFloor(y)
                    check(supported && abs(pose[0] - 42.5) < .01)
                    val result = rt.worldWorkMine(sid, tick, x, y)
                    check(result == if (n == 15) 3 else 2)
                    check(rt.waterRoad(sid, 121, 0, RootsPanel.QUERY, proof) == 0)
                    if (result == 2) {
                        check(proof.slice(0..5) == listOf(0x4d494e31, x, y, 3, n, 0))
                        check(rt.worldTile(x, y) == 3)
                    } else check(proof.all { it == 0 } && rt.worldTile(x, y) == 0)
                    if (result == 3) check(rt.worldReadSnapshot(pose, stock, meta) == 0 && meta[0] == tick)
                    val work = WorkStroke.pick(prior, sid, 1, 1, tick, pose[0], x, y,
                        result == 3, upgraded, pose[1], supported)
                    check(work.live(sid, 1, 1, tick) && work.sounding && !work.overhead)
                    check(work.matchesTarget(x, y, proof[4] / 15f))
                    val grounded = rt.worldTile(42, y) != 0
                    check(grounded == (x != 42 || result != 3))
                    check(work.footing(grounded, tick, pose[0], pose[1]))
                    check(work.footing(false, tick, pose[0], pose[1]) == !grounded)
                    val frame = work.pose(tick)
                    check(frame.sounding && frame.soundingStep == if (result == 3) 3 else (n - 1) % 12 / 2)
                    phases.add(frame.soundingStep)
                    for (walkingLeft in listOf(false, true)) {
                        val left = work.facesLeft(walkingLeft)
                        check(left == if (x == 42) walkingLeft else x < 42)
                        batch.clear()
                        batch.surveyor(0, 80f, 80f, 32f, left, frame)
                        check(SoundingArt.draw(batch, frame, 80f, 80f, 32f, left, work.upgraded))
                        check(batch.count == 2 && batch.dropped == 0)
                        val f = batch.floats
                        check((f[4] > f[6]) == left && (f[20] > f[22]) == left)
                        check(f[5] < f[7] && (f[21] > f[23]) == (frame.soundingStep in 3..4))
                    }
                    prior = work
                }
                check(phases == (0..5).toSet())
                return checkNotNull(prior)
            }

            open(shaft)
            inventory(11)
            check(sites().places.none { it.code == '8' })
            val impact = cut(42, 13)
            descend(42, 17, impact)
            val quarry = checkNotNull(sites().current)
            check(quarry.code == '8' && quarry.x == 42 && quarry.y == 17)
            inventory(12)
            reopen()
            inventory(12)
            check(rt.worldTile(42, 13) == 0 && sites().current == quarry)
            val landing = save()
            for (x in listOf(41, 43)) {
                open(landing)
                cut(x, 17)
                descend(x, 18)
                inventory(13)
                reopen()
                inventory(13)
                check(rt.worldTile(x, 17) == 0 && rt.worldTile(42, 17) == 3)
                check(rt.worldTile(84 - x, 17) == 3 && quarry in sites().places)
            }
            check(cold == 3)
            return "SOUNDING_JNI_PASS seed=142 plug=42,13 quarry=42,17 diagonal=41,43 " +
                "ticks=15 poses=6 stone=11,12,13 cold=$cold"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
