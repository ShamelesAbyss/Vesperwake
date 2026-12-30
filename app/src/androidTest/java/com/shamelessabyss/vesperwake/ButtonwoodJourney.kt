// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.core.CaveLightWindow
import com.shamelessabyss.vesperwake.core.FrameTerrainRaster
import com.shamelessabyss.vesperwake.core.NativeWorldAuthority
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.MiningReceipt
import com.shamelessabyss.vesperwake.core.MineResult
import com.shamelessabyss.vesperwake.core.StrataWindow
import kotlin.math.abs
import kotlin.math.ceil

/** Three walks from an untouched Tiny Convergence birth. A full vine and
 * its ripe neighbour must lead to one extra moss by either harvest route. */
internal object ButtonwoodJourney {
    private class BedView(private val rt: EidolithNativeRuntime) : NativeWorldAuthority {
        override fun generatedElevation(x: Int) = checkNotNull(rt.worldElevation(x))
        override fun projectedTile(x: Int, y: Int) = Tile.entries[rt.worldTile(x, y)]
        override fun readSnapshot(outPose3: DoubleArray, outInv6: IntArray, outMeta4: LongArray) =
            rt.worldReadSnapshot(outPose3, outInv6, outMeta4)
        override fun stepTick(moveAxis: Double, jumpPressed: Boolean, outPose3: DoubleArray, outMeta3: LongArray) = error("Read only")
        override fun workMine(tx: Int, ty: Int) = error("Read only")
        override fun place(tx: Int, ty: Int, tileOrdinal: Int) = error("Read only")
        override fun craft(recipeOrdinal: Int, amount: Int) = error("Read only")
        override fun craftPick() = error("Read only")
        override fun buildCamp(x0: Int, y0: Int) = error("Read only")
        override fun buildSwitchback(x0: Int, y0: Int, dir: Int) = error("Read only")
        override fun pilotCut(tx: Int, ty: Int, dir: Int) = error("Read only")
        override fun spendLumen() = error("Read only")
        override fun encode() = error("Read only")
    }

    fun verify(rt: EidolithNativeRuntime, arrive: () -> Long): String {
        val pose = DoubleArray(3)
        val meta = LongArray(4)
        val stock = IntArray(6)
        val out = IntArray(28)
        val moss = Tile.MOSS.ordinal
        val x = 89
        val y = -20
        fun trial(wait: Int, pick: Boolean, tab: Boolean = false): Int {
            var sid = arrive()
            fun read() = check(rt.worldReadSnapshot(pose, stock, meta) == 0)
            fun step() = check(rt.worldStepTick(0.0, false, pose, meta) >= 0)
            fun page(n: Int) = IntArray(28).also {
                check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
            }
            fun road(): WaterRoad {
                val trail = IntArray(28)
                val wild = IntArray(28)
                check(rt.waterRoad(sid, 0, 0, 0, trail) >= 0)
                check(rt.waterRoad(sid, 0, 0, 0x574c4431, wild) == 0)
                check(wild[0] == 0x574c4431 && wild[24] == 3 && wild[22] and 1 == 0 && wild[12] == 0 && wild[14] == 0)
                return WaterRoad(trail, sid, wild, RootsPanel(0, page(1), IntArray(0), IntArray(0), page(4), blight = page(100)))
            }
            fun notes(live: WaterRoad): List<TrailJournal.Note> {
                val bag = BackpackCatalog.fromStock(stock[2], stock[1], stock[3], stock[4], false)
                return checkNotNull(TrailJournal.read(live, bag, null, HuntGuide(live, bag)))
                    .entries(TrailJournal.Page.NOW).filter { it.title.startsWith("Pip   ") }
            }
            fun dig() {
                repeat(32) {
                    step()
                    when (val code = rt.worldWorkMine(sid, meta[0], x, y)) {
                        2 -> Unit
                        3 -> return
                        else -> error("Buttonwood pick returned $code")
                    }
                }
                error("Buttonwood pick timed out")
            }
            read()
            check(meta[0] == 212L && stock.all { it == 0 })
            repeat(wait) { step() }
            read()
            check(meta[0] == 212L + wait && abs(pose[0] - 89.5) < .03 && abs(pose[1] + .72 - y) < .03)
            check(stock.all { it == 0 })
            val live = road()
            val bed = checkNotNull(live.scenery?.blight)
            check(bed[0] == 0x43524231 && bed[1] == 2)
            val mature = wait == 1200
            if (mature) {
                check(bed.slice(3..12) == listOf(3, 88, y, 15, x, y, 15, 90, y, 15))
                check(BlightFlora.pip(bed) == 0)
                if (!pick && !tab) {
                    // Feed the real Trail panel with *no* Dig columns through
                    // the same C4 and shadow join the field uses. Repeat at
                    // three pitches, checking the stamps as well as the mouse.
                    val trail = checkNotNull(live.scenery)
                    check(trail.p[2] == 0 && trail.geology.isEmpty())
                    val left = x - 16
                    val top = y - 13
                    val cols = 33
                    val rows = 25
                    val n = cols * rows
                    val c4 = ByteArray(n * 2)
                    check(rt.worldSampleViewport(left, top, cols, rows, c4, true) == n)
                    val tiles = IntArray(n) { c4[it].toInt() and 7 }
                    val world = Sandbox.begin(541L)
                    world.nativeContinental = rt.worldIsContinental()
                    world.nativeAuthority = BedView(rt)
                    world.syncFromNativeSnapshot()
                    check(world.nativeContinental && world.x == pose[0] && world.y == pose[1])
                    val surface = checkNotNull(StrataWindow().sample(world, left, cols))
                    check(surface.elevation(16) == rt.worldElevation(x))
                    val raster = FrameTerrainRaster(world, world.terrainEpoch, left, top, cols, rows, tiles)
                    val light = CaveLightWindow(true).sampleWithRaster(world, left, top, cols, rows, raster)
                    val faces = IntArray(112)
                    repeat(4) { page(70 + it).copyInto(faces, it * 28) }
                    val dig = RootsPanel(2, page(2), IntArray(0), faces, page(4), blight = bed)
                    val b = LumenQuadBatch(4096, 1024)
                    for (u in listOf(14f, 32f, 47.5f)) {
                        var first: FloatArray? = null
                        for (panel in listOf(trail, dig)) {
                            b.clear()
                            check(!b.waylights.covers(x - 1, y))
                            b.holdForLater(LumenQuadBatch.ENCOUNTER_RESERVE)
                            panel.soil(b, 16.5f*u, 12.5f*u, pose[0], pose[1], u, pose[0], pose[1],
                                tiles, cols, rows, left, top, meta[0], c4)
                            b.waylights.blight(panel.blight, live.wild)
                            val start = b.count
                            b.waylights.draw(b, tiles, cols, left, top, light, surface, 0f, 0f, u,
                                ceil(cols*u).toInt(), ceil(rows*u).toInt())
                            check(b.count - start == 39 && b.dropped == 0 && b.waylights.bloomCount == 3)
                            check((start until b.count).count { b.flags[it] == LumenQuadBatch.TEX_SURVEYOR } == 3)
                            for (dx in -2..2) check(b.waylights.covers(x + dx, y) == (dx in -1..1))
                            val ink = b.floats.copyOfRange(start * 16, b.count * 16)
                            if (panel === trail) first = ink else check(ink.contentEquals(first))
                        }
                    }
                }
                val note = notes(live).single()
                check(note.pollen == FoxgloveInk.PIP_EAST)
                check("88, -20" in note.text && "east" in note.text && note.links == listOf(TrailJournal.Link.Work(2)))
            } else {
                check(BlightFlora.pip(bed) == -1 && notes(live).isEmpty())
            }
            check(live.permits(3) && live.slot(3) == 80 && live.command(3) == "Cut down")
            val revision = checkNotNull(live.wild)[10]
            val ordinary = rt.worldTile(x, y)
            val nest = rt.worldTile(x - 1, y)
            check(ordinary in 1..3 && nest in 1..3)
            val expected = stock.copyOf()
            expected[ordinary]++
            if (mature) expected[moss]++
            if (pick) dig() else if (tab) {
                val panel = page(2)
                val index = panel.indexOf(144)
                check(index in 3..6 && rt.waterRoad(sid, panel[1], 144, index + 3, out) == 1)
            } else check(rt.waterRoad(sid, revision, 80, 3, out) == 1)
            read()
            check(stock.contentEquals(expected) && rt.worldTile(x, y) == 0 && rt.worldTile(x - 1, y) == nest)
            if (mature) {
                check(ordinary == moss && stock[moss] == 2)
                val caption = if (pick) MiningReceipt.read(Tile.MOSS, MineResult.MINED, meta[0], 1, 1, stock[moss])
                    ?.label(meta[0], 1, 1) else MiningReceipt.cut(stock[moss])
                check(caption == "Mined Moss · +2")
            }
            check(rt.waterRoad(sid, revision, 80, 3, out) == 0)
            read()
            check(stock.contentEquals(expected) && notes(road()).isEmpty())
            val saved = checkNotNull(rt.worldEncode())
            sid = rt.worldDecode(saved)
            check(sid > 0 && saved.contentEquals(rt.worldEncode()))
            read()
            check(stock.contentEquals(expected) && rt.worldTile(x, y) == 0 && rt.worldTile(x - 1, y) == nest)
            check(notes(road()).isEmpty())
            return stock[moss] - if (ordinary == moss) 1 else 0
        }
        val early = trial(600, false)
        val trail = trial(1200, false)
        val pick = trial(1200, true)
        val dig = trial(1200, false, true)
        return "BUTTONWOOD_JNI_PASS seed=541 nest=88,-20 cut=89 early=$early trail=$trail pick=$pick dig=$dig poses=6 replay=0 cold=4 chime=0"
    }
}
