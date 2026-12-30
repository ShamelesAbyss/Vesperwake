// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import kotlin.math.abs

/** Fork Velvetdeep's paid seed-142 shelters. All taps, steering, saves
 * and canopy observations go through the production world adapter. */
internal object LoomwoodJourney {
    private const val LOOM = 0x4c4f4f4d
    private enum class Trial(val tap: Int = 0) {
        KICK(10), ORDINARY, HELD, EARLY(7), LATE(18), DARK(10), PRUNED(10)
    }

    fun verify(runner: Instrumentation, lit: ByteArray, mirrored: ByteArray,
               dark: ByteArray, pruned: ByteArray): String {
        var rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            val pose = DoubleArray(3)
            val meta = LongArray(4)
            val stock = IntArray(6)
            val ore = IntArray(4)
            val page = IntArray(28)
            var sid = 0L
            var cold = 0
            fun open(bytes: ByteArray) {
                sid = rt.worldDecode(bytes)
                check(sid > 0 && bytes.contentEquals(rt.worldEncode()))
                check(rt.worldReadSnapshot(pose, stock, meta) == 0)
            }
            fun reopen() {
                val bytes = checkNotNull(rt.worldEncode())
                val saved = pose.copyOf()
                val tick = meta[0]
                runner.runOnMainSync { rt.close() }
                rt = EidolithNativeRuntime()
                check(rt.start())
                open(bytes)
                check(meta[0] == tick && saved.contentEquals(pose))
                cold++
            }
            fun canopy(side: Int, signal: Int) {
                check(rt.waterRoad(sid, Chandelier.PAGE, 0, RootsPanel.QUERY, page) == 0)
                val expected = if (side == 0) List(13) { 0 } else listOf(
                    0x56454c31, -19, 44, side, -19 + side * 5, 34, 36, -19 - side, 43,
                    1, 15, (meta[0] % 240).toInt(), signal
                )
                val reading=Velvetdeep.read(page)
                val trail=IntArray(28)
                val health=IntArray(28)
                val wild=IntArray(28)
                check(rt.waterRoad(sid,0,0,0,trail)>=0 && trail[27]==0x54524c31)
                check(rt.waterRoad(sid,0,0,0x574c4431,wild)==0 && wild[0]==0x574c4431)
                check(rt.waterRoad(sid,1,0,RootsPanel.QUERY,health)==0 && health[0]==RootsPanel.QUERY)
                val root=RootsPanel(0,health,IntArray(0),IntArray(0))
                val hud=WaterRoad(trail,sid,wild,root,velvet=reading)
                val cue=ReliquaryCue.read(hud,false)
                check(cue==if(side!=0 && signal==LOOM)ReliquaryCue.SILK else ReliquaryCue.NONE) {
                    "Silk window at ${meta[0]} side=$side signal=$signal cue=$cue"
                }
                check(page.slice(15..27) == expected) {
                    "Loomwood tick=${meta[0]} pose=${pose.toList()} expected=$expected got=${page.slice(15..27)}"
                }
            }
            fun flight(side: Int, trial: Trial) {
                open(when (trial) {
                    Trial.DARK -> dark
                    Trial.PRUNED -> pruned
                    else -> if (side < 0) lit else mirrored
                })
                val spread = if (trial == Trial.DARK || trial == Trial.PRUNED) 0 else side
                val kicked = trial == Trial.KICK
                val start = meta[0]
                val x = pose[0]
                val y = pose[1]
                val pack = stock.copyOf()
                val lamp = if (trial == Trial.DARK) 0 else 4
                check(rt.worldTile(-19 - side, 43) == lamp)
                canopy(spread, 1)
                var peak = 0.0
                var launch: ByteArray? = null
                for (age in 1..55) {
                    // Press again above the gills as the second ascent slows.
                    val press = age == 1 || age == trial.tap ||
                        (trial == Trial.HELD && age <= 20) || (kicked && age == 20)
                    val axis = if (age <= 23) side.toDouble() else 0.0
                    check(rt.worldStepTick(axis, press, pose, meta) >= 0)
                    check(meta[0] == start + age && abs(pose[0] - x - side * .11 * minOf(age, 23)) < 1e-6)
                    peak = maxOf(peak, y - pose[1])
                    val ready = age in 7..16 && !press && (!kicked || age < 10)
                    val signal = when {
                        meta[2] and 1L != 0L -> 1
                        ready -> LOOM
                        else -> 0
                    }
                    if (age <= 20 || age == 55) canopy(spread, signal)
                    if (age == 1) check(abs(pose[2] + .282) < 1e-6)
                    if (age == 10) check(abs(pose[2] + (if (kicked) .342 else .120)) < 1e-6)
                    if (kicked && age == 10) launch = checkNotNull(rt.worldEncode())
                    if (kicked && age == 20) check(abs(pose[2] + .162) < 1e-6)
                    if (kicked && (age == 9 || age == 13)) {
                        // A fresh runtime can still take the first opening.
                        // Once spent, the ascent must continue without a refill.
                        reopen()
                        check(pack.contentEquals(stock))
                        canopy(side, if (age == 9) LOOM else 0)
                    }
                }
                check(abs(peak - (if (kicked) 5.310 else 2.352)) < 1e-6) {
                    "Loomwood $trial side=$side peak=$peak"
                }
                check(meta[2] and 5L == 5L && abs(pose[1] - y) < .01 && pose[2] == 0.0)
                check(rt.worldReadSnapshot(pose, stock, meta) == 0 && stock.contentEquals(pack))
                check(rt.worldMineralState(ore) && ore.contentEquals(intArrayOf(1, 0, 1, 0)))
                check(rt.worldTile(-19 - side, 43) == lamp)
                if (kicked) {
                    // The established VSPR format caps saved upward velocity
                    // at -.30 even on the strongest frame. No second refill.
                    open(checkNotNull(launch))
                    check(meta[0] == start + 10 && pose[2] == -.30 && stock.contentEquals(pack))
                    check(abs(pose[0] - x - side * 1.1) < 1e-6 && abs(y - pose[1] - 2.232) < 1e-6)
                    repeat(9) { i ->
                        canopy(side, 0)
                        check(rt.worldStepTick(0.0, i == 8, pose, meta) >= 0)
                    }
                    check(abs(pose[2] + .138) < 1e-6)
                }
            }
            for (trial in Trial.entries) flight(-1, trial)
            flight(1, Trial.KICK)
            check(cold == 4)
            return "LOOMWOOD_JNI_PASS seed=142 host=-19,44 sides=2 window=7,16 kick=10 " +
                "rise=5.310,2.352 held=0 early=0 late=0 third=0 dark=0 pruned=0 cold=$cold"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
