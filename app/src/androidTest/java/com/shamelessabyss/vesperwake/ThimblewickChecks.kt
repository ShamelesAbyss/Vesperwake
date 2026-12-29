// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object ThimblewickChecks {
    fun verify() {
        fun room(stage: Int, other: Int?, dir: Int = 1, t: Int = 0, depth: Int = 3): Understory {
            val row = IntArray(28)
            val shape = if (dir == 1) 3 else 1
            intArrayOf(0x554e4431, 42, 17, dir, depth, stage, t, shape).copyInto(row, 15)
            if (other != null) intArrayOf(0x44495031, other, shape xor 2).copyInto(row, 23)
            return checkNotNull(Understory.read(row))
        }
        val dark = room(0, 0, t = 238)
        val light = room(1, 0, dir = -1)
        check(Thimblewick.name(light) == "Mallow" && Thimblewick.name(dark) == "Purl")
        check(Thimblewick.changed(light, dark) === light)
        check(Thimblewick.changed(light, light) == null)
        check(Thimblewick.changed(room(1, 0, t = 16), dark) == null)
        check(Thimblewick.changed(room(1, null), room(0, null, -1)) == null)
        val pair = room(3, 3)
        check(Thimblewick.changed(pair, room(2, 3, -1)) === pair.sibling)
        check(Thimblewick.custom(pair) == null && Thimblewick.custom(dark) != null)
        check(Thimblewick.words(dark, dark.sibling) != Thimblewick.words(dark, null))

        val capacity = 2 * (Understory.LIMIT + Thimblewick.LIMIT)
        val full = LumenQuadBatch(capacity, 0)
        val detail = LumenQuadBatch(Thimblewick.LIMIT)
        val tight = LumenQuadBatch(Thimblewick.LIMIT, 1)
        val reserve = LumenQuadBatch(capacity, capacity - 2 * Understory.LIMIT)
        fun draw(bed: Understory, b: LumenQuadBatch) {
            b.clear()
            check(bed.drawPair(b, 256f, 192f, 42.5, 17.0, 32f, true, 42.5, 16.28))
            check(b.criticalDrops == 0 && b.dropped == 0)
        }
        draw(pair, full)
        draw(pair, reserve)
        check(full.count > reserve.count && reserve.count <= 2 * Understory.LIMIT)
        for (i in 0 until reserve.count * 16) check(full.floats[i] == reserve.floats[i])
        Thimblewick.draw(tight, pair, 256f, 192f, 42.5, 17.0, 32f, true, 42.5, 16.28)
        check(tight.attempted == 0)

        for (dir in listOf(-1, 1)) for (depth in 3..5) for (stage in 0..3) {
            val poses = mutableSetOf<Int>()
            for (hero in listOf(40.0, 41.5, 42.5, 43.5, 45.0)) {
                var quiet: Int? = null
                for (tick in 0..239 step 3) {
                    val bed = room(stage, 0, dir, tick, depth)
                    draw(bed, full)
                    for (motion in listOf(false, true)) {
                        detail.clear()
                        Thimblewick.draw(detail, bed, 256f, 192f, 42.5, 17.0, 32f, motion, hero, 16.28)
                        check(detail.count in 1..Thimblewick.LIMIT && detail.dropped == 0)
                        val f = detail.floats
                        for (i in 0 until detail.count * 16 step 16) {
                            val lo = if (dir > 0) f[i] - 272 else 240 - f[i+2]
                            val hi = if (dir > 0) f[i+2] - 272 else 240 - f[i]
                            check(lo >= 0 && hi <= 64 && lo < hi)
                            check(f[i+1] >= 192 - depth*32 && f[i+3] <= 192 && f[i+1] < f[i+3])
                            if (depth == 3 && lo < 32) check(f[i+1] >= 152)
                            if (bed.lit && hi > 32) check(f[i+3] <= 160)
                        }
                        var key = 1
                        for (i in 0 until detail.count * 16) key = key * 31 + f[i].toRawBits()
                        if (motion) poses.add(key) else {
                            check(quiet == null || quiet == key)
                            quiet = key
                        }
                    }
                }
            }
            check(poses.size > 18)
        }
    }
}
