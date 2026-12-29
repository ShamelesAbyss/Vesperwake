// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Host and River both exercise the submitted scene geometry. */
internal object RuskChecks {
    fun verify() {
        fun home(roost: Int) =
            Homestead(-8, 6, 3, 1, IntArray(13) { 3 }, IntArray(13), roost = roost)
        val resting = home(1)
        val guarding = home(2)
        val ink = LandmarkInk()
        val bird = TrailJournal.Portrait.RUSK
        val fisher = TrailJournal.Portrait.SEDGE
        check(ink.portrait(bird, home(0)) == null && ink.portrait(fisher, resting) == null)
        val impressions = HashSet<List<Int>>()
        for (resident in listOf(resting, guarding)) {
            val drawing = checkNotNull(ink.portrait(bird, resident))
            check(drawing.contains(0xff812941.toInt()) && impressions.add(drawing.toList()))
        }
        for (direction in listOf(-3, 3)) for (signal in 0..2) {
            val post = Homestead(-8, 6, 3, 1, IntArray(13) { 3 }, IntArray(13), direction, signal)
            val page = checkNotNull(ink.portrait(fisher, post))
            check(impressions.add(page.toList()) && ink.portrait(bird, post) == null)
            check(page.contentEquals(ink.portrait(fisher, post)))
        }
        val batch = LumenQuadBatch(Rusk.LIMIT)
        fun draw(house: Homestead?, tick: Long = 0, motion: Boolean = true, near: Boolean = false,
                 cx: Double = -7.5, cy: Double = 3.0, scale: Float = 32f) {
            batch.clear()
            Rusk.draw(batch, house, 128f, 96f, cx, cy, scale, motion, if (near) -7.5 else -18.0, 5.28, tick)
            check(batch.dropped == 0 && batch.criticalDrops == 0)
        }
        for (house in listOf(null, home(0), home(-1), home(3))) {
            draw(house)
            check(batch.attempted == 0)
        }
        for (off in listOf(-20.0, 20.0, Double.NaN)) {
            draw(guarding, cx = off)
            check(batch.attempted == 0)
            draw(guarding, cy = off)
            check(batch.attempted == 0)
        }
        for (scale in listOf(0f, Float.NaN, Float.POSITIVE_INFINITY)) {
            draw(resting, scale = scale)
            check(batch.attempted == 0)
        }
        batch.artReady = false
        draw(guarding)
        check(batch.attempted == 0)
        batch.artReady = true

        // An earlier scene layer or a later HUD reservation must leave
        // the ridge completely empty if there is no room for both wings.
        val busy = LumenQuadBatch(Rusk.LIMIT + 2, 2)
        busy.rect(0f, 0f, 1f, 1f, -1)
        Rusk.draw(busy, guarding, 128f, 96f, -7.5, 3.0, 32f, true, -7.5, 5.28, 0)
        check(busy.attempted == 1 && busy.count == 1 && busy.dropped == 0)

        // Inspect the fork on a slice through the two tail tips, then the
        // full span high above the nest. A folded wing cannot signal danger.
        fun inspect(guard: Boolean): Int {
            check(batch.count in 1..Rusk.LIMIT && batch.count == batch.attempted)
            val a = batch.floats
            var tail = 0
            var east = false
            var west = false
            var anchored = false
            var signature = 1
            for (j in 0 until batch.count) {
                val i = j * 16
                val l = a[i] - 128f
                val r = a[i + 2] - 128f
                val low = 96f - a[i + 3]
                val high = 96f - a[i + 1]
                check(l >= -48f && l < r && r <= 48f && low >= 0f && low < high && high <= 64f)
                check(batch.flags[j] == LumenQuadBatch.TEX_SOLID && a[i + 11] == 1f && a[i + 15] == 1f)
                if (low == 0f && l < 0f && r > 0f) anchored = true
                if (l <= -32f && r > -32f) {
                    for (k in low.toInt() until minOf(29, high.toInt())) tail = tail or (1 shl k)
                }
                if (high >= 52f && l <= -40f) west = true
                if (high >= 52f && r >= 40f) east = true
                for (k in i..i + 3) signature = signature * 31 + a[k].toRawBits()
            }
            check(anchored && west == guard && east == guard)
            check(Integer.bitCount(tail and (tail shl 1).inv()) == 2)
            return signature
        }
        val still = mutableSetOf<Int>()
        for (house in listOf(resting, guarding)) {
            val guard = house.roost == 2
            draw(house, motion = false)
            val key = inspect(guard)
            check(still.add(key))
            for (near in listOf(false, true)) {
                val poses = mutableSetOf<Int>()
                for (tick in 0L..239L) {
                    draw(house, tick, near = near)
                    poses.add(inspect(guard))
                }
                check(poses.size >= 8)
                draw(house, Long.MAX_VALUE, motion = false, near = near)
                check(inspect(guard) == key)
            }
            draw(house, 42)
            val away = inspect(guard)
            draw(house, 42, near = true)
            check((inspect(guard) == away) == guard)
        }

        // Floor is the top face of the lintel, not the Hero or the camera.
        draw(resting, cx = -8.0, cy = 4.0, scale = 24f)
        val a = batch.floats
        check(batch.count > 0 && a[3] == 72f && (a[0] + a[2]) * .5f == 140f)
    }
}
