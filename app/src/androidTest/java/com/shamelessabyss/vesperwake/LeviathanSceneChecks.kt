// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** JVM command checks against the same Vulkan encoder used by the Android frame. */
object LeviathanSceneChecks {
    private const val HUNT = 1 shl 25

    private fun wild(boss: Int = 0, phase: Int = if (boss == 0) 0 else 1) = IntArray(28).apply {
        this[0] = 0x574c4431
        this[11] = boss
        this[14] = phase
    }

    private fun frame(shots: Int = 0, links: Int = 0, animals: Int = 0) =
        IntArray(8 + 6*shots + 3*links + 4*animals).apply {
            this[0] = 0x4c455631
            this[1] = shots
            this[2] = links
            this[3] = animals
        }

    private fun decode(data: IntArray, boss: Int = 0) =
        checkNotNull(LeviathanScene.decode(data, data.size, wild(boss)))

    private fun LeviathanScene.bg(b: LumenQuadBatch, motion: Boolean = true) {
        b.clear()
        background(b, 320f, 180f, 0.0, 0.0, 32f, 0.0, 257L, motion)
    }

    private fun LeviathanScene.fg(b: LumenQuadBatch, latest: RootsPanel? = null, motion: Boolean = true) {
        b.clear()
        shots(b, 320f, 180f, 0.0, 0.0, 32f, latest, motion)
    }

    @JvmStatic fun main(args: Array<String>) {
        val b = LumenQuadBatch(1536, 320)
        val sample = frame(1, 1, 1)
        fun rejected(src: IntArray, used: Int = src.size, w: IntArray = wild()) =
            check(LeviathanScene.decode(src, used, w) == null)
        rejected(frame())
        rejected(IntArray(1))
        for (used in -1 until sample.size) rejected(sample, used)
        rejected(sample, sample.size+1)
        rejected(sample + 0)
        rejected(sample.copyOf().apply { this[0]++ })
        rejected(sample, w = wild(3, 4))
        rejected(sample, w = IntArray(28))
        rejected(sample, w = wild(11))
        for (j in 1..3) for (n in intArrayOf(-1, Int.MIN_VALUE, Int.MAX_VALUE))
            rejected(sample.copyOf().apply { this[j] = n })
        rejected(frame(65))
        rejected(frame(links = 17))
        rejected(frame(animals = 33))

        // Mixed packet with nonzero offsets. Modifying the reused JNI buffer
        // must not alter a previously published render frame.
        val scratch = sample.copyOf(640)
        intArrayOf(4, -64, 32, 960, 0, 12, 0, 0, 0, 34 or (7 shl 16), 64, -64, 20)
            .copyInto(scratch, 8)
        val live = checkNotNull(LeviathanScene.decode(scratch, sample.size, wild()))
        scratch.fill(0)
        live.bg(b)
        check(b.count == 15 && b.flags[0] == 8 && b.dropped == 0)
        val f = b.floats
        check(f[0] == 352f && f[1] == 148f && f[2] == 32f && f[3] == 17f)
        check(f[4] == 34f && f[5] == -1f && f[6] == 8f && f[7] == 0f && f[8] == 1f)
        check(f[9] in 0f..15f && f[10] == 0f && f[15] == 3f)
        check(f[14*16+2] == 352f) // half-health bar ends at centre
        live.bg(b, false)
        check(f[3] == 0f && f[8] == 0f && b.count == 15)
        live.fg(b)
        check(b.count == 6 && b.flags[0] == LumenQuadBatch.FX_WEAPON_TRAIL)
        check(b.flags[4] == LumenQuadBatch.FX_EMISSIVE_GLOW)
        check(f[4*16] == 282f && f[4*16+1] == 190f && f[0] < f[4*16])
        live.fg(b, motion = false)
        check((0 until b.count).all { b.flags[it] == 0 })

        val attack = frame(animals = 5)
        intArrayOf(11 or (8 shl 16), -64, 64, 40, 3, 0, 0, 40, 44, 0, 0, 40,
            8, 64, 64, 0, 9, Int.MAX_VALUE, 0, 40).copyInto(attack, 8)
        decode(attack).bg(b)
        check(b.count == 4 && f[5] == 1f && f[6] == 9f)
        decode(attack, 1).bg(b)
        check(b.count == 0)

        // Only the exact latest hunt record is already covered by Aurelia.
        val volley = frame(5)
        intArrayOf(HUNT+4, -64, 0, 12, 0, 8, HUNT+4, -64, 0, 12, 0, 8,
            4, -64, 0, 12, 0, 8, HUNT+4, 200, 0, 12, 0, 8, 13, 0, 0, 12, 0, 8)
            .copyInto(volley, 8)
        fun cast(burst: Boolean) = RootsPanel(0, IntArray(28), IntArray(0), IntArray(0),
            castX = -64, castY = 0, castWord = if (burst) 0x1004 else 4)
        val hunt = decode(volley, 2)
        hunt.fg(b, cast(false))
        check(b.count == 18)
        hunt.fg(b, cast(true))
        check(b.count == 24)
        hunt.fg(b)
        check(b.count == 24)
        decode(volley).fg(b)
        check(b.count == 6)

        val chain = frame(links = 3)
        intArrayOf(0, 0, 0, -90, 0, 1, -180, 0, 2).copyInto(chain, 8)
        for (boss in 0..10) {
            decode(chain, boss).bg(b)
            check(b.count == if (boss == 2 || boss == 3 || boss == 6) 12 else 0)
        }
        val shortChain = LumenQuadBatch(5)
        decode(chain, 2).bg(shortChain)
        check(shortChain.count == 0 && shortChain.dropped == 0)

        // A native parry changes ownership, even while the kind remains 7.
        val returned = frame(2)
        intArrayOf(7, 64, 0, 960, 0, 7, 7 or (1 shl 16), -64, 0, -960, 0, 7).copyInto(returned, 8)
        decode(returned).fg(b)
        check(b.count == 12)
        check(f[4*16+8] > f[4*16+9] && f[10*16+8] < f[10*16+9])
        check(f[0] > f[4*16] && f[6*16] < f[10*16])

        val crowded = frame(64, 16, 32)
        for (j in 0 until 64) {
            intArrayOf(j%13, 64, 64, 64, 0, 8).copyInto(crowded, 8+6*j)
        }
        for (j in 0 until 32) {
            intArrayOf(4+j, 64, 64, 40).copyInto(crowded, 8+64*6+16*3+4*j)
        }
        val max = decode(crowded)
        max.fg(b)
        check(b.count == 384 && b.dropped == 0)
        max.bg(b)
        check(b.count == 4 && (0..3).all { b.flags[it] == 8 })

        // A lone remaining pair goes to the hostile shot, even if packed last.
        crowded[8+63*6] = 7 or (1 shl 16)
        crowded[9+63*6] = -64
        val small = LumenQuadBatch(322, 320)
        decode(crowded).fg(small)
        check(small.count == 2 && small.floats[2] < 320f)
        repeat(320) { small.rect(0f, 0f, 1f, 1f, -1, LumenQuadBatch.FLAG_CRITICAL) }
        check(small.count == 322 && small.dropped == 0)

        val stuck = frame(3)
        intArrayOf(1 shl 24, 0, 0, 600, -400, 3, 0, Int.MAX_VALUE, 0, 64, 0, 7,
            2, 0, Int.MIN_VALUE, 64, 0, 7).copyInto(stuck, 8)
        decode(stuck).fg(b)
        check(b.count == 2)
        println("LEV1 projection, contacts, wind-up, chain, cast ownership and HUD budget passed")
    }
}
