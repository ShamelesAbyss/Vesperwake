// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.GrapplePreview
import kotlin.math.abs
import kotlin.math.hypot

/** Spend the last two purchased earth from Longpoint on opposing holds.
 * The grapple is a field action, not a second item or an alternate solver. */
internal object HighlineJourney {
    fun verify(rt: EidolithNativeRuntime, spear: ByteArray): String {
        val pose = DoubleArray(3)
        val meta = LongArray(4)
        val stock = IntArray(6)
        val reply = IntArray(28)
        var sid = 0L
        fun page(n: Int) = IntArray(28).also {
            check(rt.waterRoad(sid, n, 0, RootsPanel.QUERY, it) == 0)
        }
        fun hook(aim: Int, session: Long = sid): Int {
            check(rt.waterRoad(sid, 0, 0, 0x574c4431, reply) == 0 && reply[14] == 0)
            return rt.waterRoad(session, reply[10], 259, aim, reply)
        }
        fun step(axis: Double = 0.0, jump: Boolean = false) =
            check(rt.worldStepTick(axis, jump, pose, meta) >= 0)
        fun earth(count: Int) {
            check(rt.worldReadSnapshot(pose, stock, meta) == 0)
            check(stock[2] == count && page(1)[8] == 10 && page(5)[17] == 1)
        }
        fun save() = checkNotNull(rt.worldEncode())
        fun detached() {
            check(page(96).slice(20..22) == listOf(0, 0, 0) && page(99).all { it == 0 })
        }
        fun open(bytes: ByteArray, count: Int = 0) {
            sid = rt.worldDecode(bytes)
            check(sid > 0 && bytes.contentEquals(save()))
            earth(count)
            detached()
        }
        fun preview(aim: Int): GrapplePreview? {
            val query = GrapplePreview.page(aim)
            return GrapplePreview.read(query, page(query), sid)
        }

        open(spear, 2)
        val up = -100 and 65535
        check(preview(up) == null && hook(up) == 0)
        for (x in intArrayOf(50, 54)) {
            step()
            check(rt.worldTile(x, -3) == 0 && rt.worldPlace(sid, meta[0], x, -3, 2) == 0)
        }
        earth(0)
        val rig = save()
        for (side in intArrayOf(1, -1)) {
            val previousSession = sid
            open(rig)
            val x = 52 + side * 2
            val aim = (side * 47 shl 16) or (-88 and 65535)
            val target = checkNotNull(preview(aim))
            check(target.column == x && target.row == -3 && rt.worldTile(x, -3) == 2)
            check(sid != previousSession && hook(aim, previousSession) == -1)
            detached()
            check(hook(aim) == 1 && preview(aim) == null && rig.contentEquals(save()))
            val start = page(99)
            check(Mooring.accepts(start, x, -3) && start[3] == start[4] && start[5] == 0)
            check(abs(start[3] - 1024 * hypot(x + .5 - pose[0], -2.5 - pose[1])) < 1)
            var prior = start
            val evidence = mutableSetOf<TrailPose>()
            for (tick in 1..90) {
                val x0 = pose[0]
                val y0 = pose[1]
                if (tick in 50..59) {
                    check(rt.waterRoad(sid, meta[0].toInt(), 264, 1, reply) == 1)
                    check(rt.waterRoad(sid, meta[0].toInt(), 264, 1, reply) == 0)
                }
                step(if (tick <= 17) side.toDouble() else 0.0, tick == 2 || tick == 5 || tick == 14)
                val dx = pose[0] - x0
                val dy = pose[1] - y0
                val grounded = meta[2] and 1L != 0L
                val a = page(96)
                check(a[20] == 1 && a[21] == x && a[22] == -3 && grounded == (tick == 1))
                val line = page(99)
                check(Mooring.accepts(line, x, -3) && !line.contentEquals(prior))
                when (tick) {
                    1 -> check(side * dx > .11 && abs(dy) < .001)
                    2 -> check(dy < -.28 && line[3] == start[3] && line[4] == start[4])
                    5, 14 -> check(prior[4] - line[4] in 869..872 && prior[3] - line[3] in 81..83)
                    17 -> check(side * dx > .28 && side * (pose[0] - x - .5) > 1.5)
                    29 -> check(side * dx < -.16 && line[5] > 150 && line[3] == line[4])
                    45 -> check(dy < 0 && line[5] > 60 && side * (pose[0] - x - .5) < -.9)
                    in 50..59 -> check(line[3] - prior[3] in 81..83 && line[3] == line[4])
                    60 -> check(line[3] == prior[3] && line[3] < start[3] && dy > 0)
                    80 -> check(side * dx > .17 && dy < 0 && line[3] == prior[3])
                }
                val gear = page(5)
                fun kit(p: IntArray?) = RootsPanel(0, gear, IntArray(0), IntArray(0),
                    worn = gear[17], hooked = a[20] == 1, hookX = a[21], hookY = a[22], cord = p)
                val hero = kit(line)
                val base = TrailPose.choose(hero, grounded, false, dx != 0.0, meta[0], true)
                fun select(panel: RootsPanel?, animate: Boolean = true) =
                    Highline.stance(base, panel, pose[0], pose[1], dx, dy, grounded, meta[0], animate)
                val drawn = select(hero)
                check(select(hero, false) == base)
                check(drawn.highline && (drawn.lineStep in 10..11) == grounded) { "Side $side tick $tick returned $drawn" }
                evidence.add(drawn)
                val face=Highline.left(hero, pose[0], side<0)
                for(unit in listOf(8.75f,32f,63.125f)) {
                    val b=LumenQuadBatch(156,32)
                    val cy=208f+if(grounded)1f else 0f
                    check(Highline.chain(b,drawn,hero,face,200f,208f,cy,unit,pose[0],pose[1]))
                    check(b.count in 12..60 && b.dropped==0)
                    // Even at fractional fold scales adjacent rectangles
                    // overlap by a full pixel, including the wrist joint.
                    for(i in 1 until b.count) {
                        val end=i*16
                        for(axis in 0..1) {
                            val hi=minOf(b.floats[end+axis+2],b.floats[end+axis-14])
                            val lo=maxOf(b.floats[end+axis],b.floats[end+axis-16])
                            check(hi-lo>=1f) { "chain gap tick $tick step $i scale $unit" }
                        }
                    }
                    val at=16*(b.count-1)
                    val gripX=200f+(if(face)-drawn.lineX else drawn.lineX)*unit/32f
                    val gripY=cy+drawn.lineY*unit/32f
                    check(abs((b.floats[at]+b.floats[at+2])*.5f-gripX)<.001f)
                    check(abs((b.floats[at+1]+b.floats[at+3])*.5f-gripY)<.001f)
                    b.clear()
                    b.holdForLater(1)
                    check(!Highline.chain(b,drawn,hero,face,200f,208f,cy,unit,pose[0],pose[1]))
                    check(b.attempted==0)
                }
                if (tick == 29 || tick == 45) {
                    val left = x + .5 < pose[0]
                    check(Highline.left(hero, pose[0], !left) == left)
                    check(select(kit(null)) == base)
                    val wrong = kit(line.copyOf().apply { this[1] += 1 })
                    check(select(wrong) == base && Highline.left(wrong, pose[0], !left) == !left)
                    check(select(kit(line.copyOf().apply { this[5] = 257 })) == base)
                    val batch = LumenQuadBatch(64, 2)
                    check(Mooring.draw(batch, line, x, -3, 300f, 200f,
                        ((x + .5 - pose[0]) * 32).toFloat(), ((-2.5 - pose[1]) * 32).toFloat(), 32f))
                    check(batch.count in 12..60 && batch.dropped == 0)
                }
                prior = line
            }
            check(evidence.map { it.lineStep }.containsAll((0..9).toList()))
            val airborne = save()
            val releasedAt = pose.copyOf()
            check(hook(0) == 1 && airborne.contentEquals(save()))
            detached()
            repeat(60) { step() }
            check(meta[2] and 1L != 0L && pose[1] > releasedAt[1] + .9 && abs(pose[1] - 1.28) < .02)
            detached()
            open(airborne)
            check(pose.contentEquals(releasedAt) && rt.worldTile(x, -3) == 2)
            repeat(60) { step() }
            check(meta[2] and 1L != 0L)
            detached()

            // Removing the actual support drops the line on the next tick.
            open(rig)
            check(hook(aim) == 1)
            repeat(96) {
                val x0 = pose[0]
                val y0 = pose[1]
                step()
                val a = page(96)
                val hero = RootsPanel(0, page(1), IntArray(0), IntArray(0),
                    hooked = a[20] == 1, hookX = a[21], hookY = a[22], cord = page(99))
                check(meta[2] and 1L != 0L && hero.hooked)
                val base = TrailPose.choose(hero, true, false, x0 != pose[0], meta[0], true)
                val drawn = Highline.stance(base, hero, pose[0], pose[1],
                    pose[0] - x0, pose[1] - y0, true, meta[0], true)
                check(drawn.lineStep in 10..11)
                evidence.add(drawn)
            }
            check(evidence.map { it.lineStep }.sorted() == (0..11).toList())
            for (i in 1..64) {
                step()
                when (val r = rt.worldWorkMine(sid, meta[0], x, -3)) {
                    2 -> Unit
                    3 -> break
                    else -> error("Highline mining $x,-3 failed with $r")
                }
            }
            step()
            check(rt.worldTile(x, -3) == 0 && preview(aim) == null)
            earth(1)
            detached()
        }
        open(spear, 2)
        return "HIGHLINE_JNI_PASS seed=142 anchors=50,54 row=-3 paid=2 reel=2 payout=10 release=2 reopen=2 stale=0"
    }
}
