// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** Two wall-dwelling sporefolk. The west wall belongs to a potter, the east
 * to a weaver. Light can change which seam gets the pick without swapping
 * the tenants. The living rock, soil, lamp and moss all come from UND1. */
internal object Thimblewick {
    const val LIMIT = 72
    private const val INK = 0xff1b112b.toInt()
    private const val CLAY = 0xff71314a.toInt()
    private const val COPPER = 0xffca5441.toInt()
    private const val AMBER = 0xffffaf49.toInt()
    private const val CREAM = 0xfffff5b7.toInt()
    private const val REEF = 0xff157975.toInt()
    private const val FOAM = 0xff7dffbd.toInt()
    private const val SCARF = 0xffff5443.toInt()

    // Tell the two voices apart even when the focus has moved to the far wall.
    fun name(bed: Understory) = if (bed.dir < 0) "Mallow" else "Purl"

    fun words(bed: Understory, other: Understory?): String {
        val potter = bed.dir < 0
        return when (bed.stage) {
            1 -> if (potter) "Hear that hiss? Your lamp is firing my pots. Even the stone under me is going soft."
                else "What a sun! Pull up the stone under my hem. I can stitch earth into the gap."
            2 -> if (potter) "Soft earth in the mould. Stand in the middle and take your light back. Gently."
                else "A knot for each of us. Lift your lamp from the middle and watch them come undone."
            3 -> when {
                other?.stage == 3 -> if (potter) "Two cradles! I’ve made a cup no bigger than a raindrop."
                    else "A seed for an axe carrier with room in the pouch. Count yours in Grove."
                potter -> "Shh. Look under the eaves. My smallest pot is somebody’s bed."
                else -> "I was saving that shawl for winter. It makes a very fine nest."
            }
            else -> when {
                other == null -> if (potter) "I keep a spare bowl. There used to be a loom across the way."
                    else "One end of my thread hangs loose. I miss the clatter of little cups."
                other.stage == 3 -> if (potter) "Purl has a little one! I could use a lamp out on my shelf."
                    else "A cradle west of here. Now I need something softer than stone."
                potter -> "Our oldest cups have fish pressed into them. This roof was once the bed of a sea."
                else -> "I spin the roots while they’re blue. They reach for any light you leave on the ledge."
            }
        }
    }

    fun custom(bed: Understory): String? = when {
        bed.sibling == null -> "If a lamp still burns over a cut, tuck earth in the gap. Lift the lamp from the middle."
        bed.stage == 3 && bed.sibling.stage == 3 -> null
        else -> "Their custom is a seed for the surface. Bring a Grove axe and room in your seed pouch. Grow one bed from earth while the other holds moss."
    }

    // One cue per change. Compare the same wall in consecutive surveys,
    // even when lifting the first lamp promoted the other wall.
    fun changed(now: Understory?, before: Understory?): Understory? {
        if (now == null || before == null || now.x != before.x || now.floor != before.floor ||
            now.depth != before.depth || (now.phase - before.phase + 240) % 240 !in 0..12) return null
        fun woke(bed: Understory): Boolean {
            val old = if (before.dir == bed.dir) before else before.sibling ?: return false
            return old.variant == bed.variant &&
                (old.stage == 2 && bed.stage == 3 || !old.lit && bed.lit)
        }
        return if (woke(now)) now else now.sibling?.takeIf { woke(it) }
    }

    // Called only after painting the corresponding visible, surveyed shelf.
    fun draw(b: LumenQuadBatch, bed: Understory, mx: Float, my: Float, cx: Double, cy: Double,
             u: Float, animate: Boolean, heroX: Double, heroY: Double,
             table: Boolean = bed.stage == 3 && bed.sibling?.stage == 3) {
        if (!b.canFitScene(LIMIT)) return
        val dir = bed.dir
        val potter = dir < 0
        val edge = bed.x + if (potter) 0 else 1
        val ox = mx + (edge - cx).toFloat() * u
        val oy = my + (bed.floor - cy).toFloat() * u
        val q = u / 32
        fun cut(x: Int, z: Int, w: Int, h: Int, top: Int, foot: Int = top) {
            val a = ox + dir * x * q
            val d = ox + dir * (x + w) * q
            b.gradient(minOf(a, d), oy - (z + h) * q, maxOf(a, d), oy - z * q, top, foot)
        }
        val planted = bed.stage == 3
        val t = if (animate) (bed.phase + 29 * bed.variant) % 240 else 64
        val dx = dir * (heroX - edge)
        val near = dx in -1.35..2.0 && abs(heroY - bed.floor + .72) < .85
        val shy = near && dx in .0..1.0
        val lit = bed.lit || planted
        val glow = if (lit) CREAM else AMBER
        val crown = if (potter) FOAM else 0xffffac82.toInt()
        val coat = if (potter) REEF else COPPER

        // Carved ledge with a crooked window and a tiled hood. The glow
        // stops a full tile above an occupied socket, including at dusk.
        val sill = if (bed.depth == 3) 34 else 42
        cut(36, sill, 28, 24, 0x00fa9757, if (lit) 0x88ff9354.toInt() else 0x35ff8254)
        cut(38, sill, 26, 4, COPPER, INK)
        cut(42, sill + 4, 20, 11, CLAY, INK)
        cut(45, sill + 5, 13, 9, INK)
        cut(47, sill + 6, 9, 7, glow, COPPER)
        cut(50, sill + 6, 2, 8, CLAY)
        cut(40, sill + 14, 24, 3, crown, coat)
        cut(44, sill + 17, 20, 3, coat, INK)
        cut(48, sill + 20, 16, 2, crown)
        if (lit) {
            cut(39, sill + 3, 24, 1, AMBER)
            cut(41, sill + 8, 2, 6, CLAY)
            cut(39, sill + 6, 5, 4, CREAM, AMBER)
        }

        // A pottery funnel on the west sill, a rack of silk on the east.
        if (potter) {
            cut(56, sill + 18, 5, 8, COPPER, CLAY)
            cut(55, sill + 25, 7, 2, AMBER)
            cut(56, sill + 26, 5, 1, INK)
        } else {
            cut(37, sill + 4, 2, 14, CLAY)
            cut(36, sill + 17, 5, 2, AMBER)
            cut(35, sill + 7, 6, 7, FOAM, REEF)
            cut(35, sill + 9, 6, 1, CREAM)
        }

        // The lower room opens only over living moss. A wild sporeling
        // peeks over the rim of a clay cot, asleep when the player comes close.
        if (planted) {
            cut(34, 0, 30, 29, 0x0033584b, 0x986ad471.toInt())
            cut(37, 0, 24, 19, CLAY, INK)
            cut(41, 2, 16, 15, INK)
            cut(34, 18, 30, 4, FOAM, REEF)
            cut(37, 22, 24, 4, REEF, INK)
            cut(42, 26, 14, 3, FOAM, REEF)
            cut(45, 29, 7, 2, CREAM)
            val peek = if (near) 0 else abs(t % 80 - 40) / 12
            cut(43, 6, 11, 6 + peek, AMBER, COPPER)
            cut(45, 12 + peek, 7, 2, CREAM)
            for (i in 0..1) cut(45 + 5*i, 8 + peek, 2, if (near) 1 else 3, INK)
            cut(40, 5, 17, 2, CREAM, AMBER)
            cut(42, 2, 13, 3, COPPER, CLAY)
        }

        // Short heel-to-toe patrol. Keep every foot and tool inside the
        // inner column. A visitor draws a greeting, a close step a duck.
        val p = if (shy) 20 else if (near) 12 else 11 + abs(t % 120 - 60) / 7
        val stride = if (near) 0 else (t / 8) % 4
        val lift = if (shy) -3 else if (stride == 1 || stride == 3 || near && t % 90 < 22) 1 else 0
        val turn = if (dx > .85 && near || !near && t % 120 >= 60) 1 else -1
        val z = 9 + lift
        cut(p - 9, 0, 18, 2, 0x9c18112c.toInt())
        for (s in -1..1 step 2) {
            val foot = p + s * (if (stride == 2) 5 else 3)
            val step = if (stride == s + 2) 2 else 0
            cut(foot - 2, step, 5, 5, CLAY, INK)
            cut(foot - 1, step + 1, 3, 2, AMBER, COPPER)
        }
        cut(p - 7, 3, 14, z - 2, INK)
        cut(p - 5, 4, 10, z - 3, crown, coat)
        cut(p - 7, z, 14, 9, INK)
        cut(p - 5, z + 2, 10, 6, 0xff452443.toInt(), INK)
        val blink = if (t in 151..156 || shy) 1 else 4
        for (i in 0..1) cut(p - 4 + i*6 + turn, z + 3, 2, blink, CREAM)
        cut(p - 7, z - 2, 14, 3, SCARF)
        cut(p - 2 - 4*turn, z - 4, 4, 4, AMBER, COPPER)
        val h = z + 8
        cut(p - 11, h - 1, 22, 4, INK)
        cut(p - 10, h, 20, 2, CREAM, AMBER)
        cut(p - 9, h + 2, 18, 4, coat, INK)
        cut(p - 7, h + 6, 14, 3, crown, coat)
        if (potter) {
            // Turned clay bowl worn brim down, a handle behind the ear.
            cut(p + 6, h - 5, 5, 6, CLAY, INK)
            cut(p + 7, h - 4, 3, 4, AMBER, COPPER)
            cut(p + 7, h - 3, 2, 2, INK)
            cut(p - 5, h + 9, 10, 3, CREAM, crown)
            cut(p - 3, h + 12, 6, 2, AMBER, COPPER)
            cut(p - 6, h + 4, 3, 2, FOAM)
            cut(p + 2, h + 3, 4, 3, FOAM)
        } else {
            // Silk twists into a trailing point, with a green bobbin.
            cut(p + 6, h - 6, 4, 9, CLAY, COPPER)
            cut(p + 7, h - 9, 3, 4, FOAM, REEF)
            cut(p - 4, h + 9, 11, 3, SCARF, COPPER)
            cut(p, h + 12, 9, 2, AMBER)
            cut(p + 6, h + 10, 5, 3, CREAM, FOAM)
            cut(p - 6, h + 9, 4, 3, CREAM, SCARF)
            cut(p + 2, h + 9, 4, 2, AMBER)
            cut(p - 7, h + 4, 14, 2, SCARF)
        }
        val hand = if (near && !shy) z + 1 + abs(t % 48 - 24) / 6 else z - 1
        cut(p + turn*8 - 2, hand - 3, 4, 5, INK, coat)
        cut(p + turn*8 - 1, hand, 3, 3, CREAM, AMBER)
        if (table && potter && near && !shy) {
            // A third bowl, held towards the landing. Steam rises into the
            // gap beside the brim. Reduced motion keeps the invitation.
            cut(0, 4, 10, 4, CLAY, INK)
            cut(2, 3, 6, 2, COPPER, CLAY)
            cut(1, 6, 8, 2, AMBER, COPPER)
            cut(0, 8, 10, 2, CREAM, AMBER)
            cut(2, 9, 5, 1, FOAM)
            val warmth = t % 48 / 8
            for (i in 0..2) {
                val rise = (warmth + 2*i) % 6
                cut(1 + (if (rise in 2..4) 2 else 0), 11 + 2*rise, 2, 3, 0xaffff5b7.toInt(), 0x44ffe289)
            }
        } else if (!near) {
            val bundle = p + turn*7
            if (potter) {
                cut(bundle - 3, 4, 6, 4, COPPER, CLAY)
                cut(bundle - 2, 8, 4, 2, AMBER)
            } else {
                cut(bundle - 1, 3, 2, 12, AMBER, COPPER)
                cut(bundle - 3, 5, 6, 5, FOAM, REEF)
            }
        }
    }
}
