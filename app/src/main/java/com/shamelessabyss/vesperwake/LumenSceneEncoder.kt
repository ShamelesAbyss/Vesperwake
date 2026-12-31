// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.PrismaAtlas
import kotlin.math.max
import kotlin.math.min

/**
 * Zero-allocation flat quad stream encoder feeding LUMEN's unified Vulkan GPU graphics pipeline.
 * Matches `QuadInstance` in `eidolith_lumen_vk.cpp` (16 floats + 1 uint texture flag):
 *   [0..3]  rect_px (x0, y0, x1, y1) in logical View pixels
 *   [4..7]  uv_rect (u0, v0, u1, v1)
 *   [8..11] color_top (r, g, b, a)
 *   [12..15] color_bot (r, g, b, a)
 *   flags: 0 = solid/gradient, 1 = terrain atlas, 2 = surveyor atlas, 3 = UI glyph atlas, 4 = scene atlas
 */
internal class LumenQuadBatch(val maxQuads: Int = MAX_QUADS, private val reserveForHud:Int=0) {
    init { require(reserveForHud in 0..maxQuads) }
    internal val waylights=Waylights()
    internal val deckPaint=DeckPaint()
    private var criticalCount=0
    private var sceneLimit=maxQuads-reserveForHud

    /** Bound earlier decoration without sorting translucent quads or borrowing
     * from touch feedback. Leave the next paint phase its own headroom. */
    internal fun holdForLater(n:Int) {
        require(n in 0..(maxQuads-reserveForHud))
        sceneLimit=maxQuads-reserveForHud-n
    }
    val floats = FloatArray(maxQuads * 16)
    val flags = IntArray(maxQuads)
    var count: Int = 0
        private set

    var artReady=true
    var signalClothReady=false
    var joineryReady=false
    // Travel with the atlas bound to this field, including after a fold.
    var pearlFrondsReady=false
    var groundCoverCuts=0
    var attempted=0
        private set
    var criticalDrops=0
        private set
    var dropped=0
        private set
    var culled=0
        private set
    var peak=0
        private set

    /** Preflight a complete, noncritical drawing without spending the HUD reserve. */
    internal fun canFitScene(n:Int):Boolean =
        n>=0 && n<=maxQuads-count && n<=sceneLimit-(count-criticalCount)

    private fun reserve(flags:Int):Boolean {
        attempted++
        val critical=flags and FLAG_CRITICAL!=0
        if(count>=maxQuads || (!critical && count-criticalCount>=sceneLimit)) {
            if(critical)criticalDrops++
            dropped++
            return false
        }
        if(critical) criticalCount++
        if(count>=peak) peak=count+1
        return true
    }

    fun cull() { attempted++; culled++ }

    fun clear() {
        waylights.clear()
        groundCoverCuts=0
        criticalCount=0
        sceneLimit=maxQuads-reserveForHud
        attempted=0
        dropped=0
        criticalDrops=0
        culled=0
        count = 0
    }

    fun rect(x0: Float, y0: Float, x1: Float, y1: Float, argb: Int, extraFlags: Int = 0) {
        gradient(x0, y0, x1, y1, argb, argb, extraFlags)
    }

    fun gradient(x0: Float, y0: Float, x1: Float, y1: Float, topArgb: Int, botArgb: Int, extraFlags: Int = 0) {
        if (!reserve(extraFlags)) return
        val o = count * 16
        floats[o] = x0; floats[o + 1] = y0; floats[o + 2] = x1; floats[o + 3] = y1
        floats[o + 4] = 0f; floats[o + 5] = 0f; floats[o + 6] = 0f; floats[o + 7] = 0f
        floats[o + 8] = ((topArgb ushr 16) and 0xFF) / 255f
        floats[o + 9] = ((topArgb ushr 8) and 0xFF) / 255f
        floats[o + 10] = (topArgb and 0xFF) / 255f
        floats[o + 11] = ((topArgb ushr 24) and 0xFF) / 255f
        floats[o + 12] = ((botArgb ushr 16) and 0xFF) / 255f
        floats[o + 13] = ((botArgb ushr 8) and 0xFF) / 255f
        floats[o + 14] = (botArgb and 0xFF) / 255f
        floats[o + 15] = ((botArgb ushr 24) and 0xFF) / 255f
        flags[count] = TEX_SOLID or extraFlags
        count++
    }

    fun strokeRect(x0: Float, y0: Float, x1: Float, y1: Float, thickness: Float, argb: Int, extraFlags: Int = 0) {
        val t = thickness.coerceAtLeast(1f)
        rect(x0, y0, x1, y0 + t, argb, extraFlags)
        rect(x0, y1 - t, x1, y1, argb, extraFlags)
        rect(x0, y0 + t, x0 + t, y1 - t, argb, extraFlags)
        rect(x1 - t, y0 + t, x1, y1 - t, argb, extraFlags)
    }

    fun panel(x0: Float, y0: Float, x1: Float, y1: Float, fillArgb: Int, borderArgb: Int, borderPx: Float, extraFlags: Int = 0) {
        rect(x0, y0, x1, y1, fillArgb, extraFlags)
        strokeRect(x0, y0, x1, y1, borderPx, borderArgb, extraFlags)
    }

    fun textured(
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        u0: Float,
        v0: Float,
        u1: Float,
        v1: Float,
        tintArgb: Int,
        texFlag: Int,
    ) {
        if (!reserve(texFlag)) return
        val r = ((tintArgb ushr 16) and 0xFF) / 255f
        val g = ((tintArgb ushr 8) and 0xFF) / 255f
        val b = (tintArgb and 0xFF) / 255f
        val a = ((tintArgb ushr 24) and 0xFF) / 255f
        val o = count * 16
        floats[o] = x0; floats[o + 1] = y0; floats[o + 2] = x1; floats[o + 3] = y1
        floats[o + 4] = u0; floats[o + 5] = v0; floats[o + 6] = u1; floats[o + 7] = v1
        floats[o + 8] = r; floats[o + 9] = g; floats[o + 10] = b; floats[o + 11] = a
        floats[o + 12] = r; floats[o + 13] = g; floats[o + 14] = b; floats[o + 15] = a
        flags[count] = texFlag
        count++
    }

    fun surveyor(frame: Int, centerX: Float, centerY: Float, unit: Float, facingLeft: Boolean, pose:TrailPose=TrailPose.NORMAL) {
        if (frame !in 0 until PrismaAtlas.SURVEYOR_COUNT || unit <= 0f) return
        val reg=if(pose==TrailPose.NORMAL) PrismaAtlas.surveyor(frame) else null
        val l=reg?.left ?: TrailSheet.left(pose)
        val t=reg?.top ?: TrailSheet.top(pose)
        val uLeft=l*TrailSheet.U
        val uRight=(l+PrismaAtlas.SURVEYOR_FRAME_WIDTH)*TrailSheet.U
        val u0 = if (facingLeft) uRight else uLeft
        val u1 = if (facingLeft) uLeft else uRight
        val v0=t*TrailSheet.V
        val v1=(t+PrismaAtlas.SURVEYOR_FRAME_HEIGHT)*TrailSheet.V
        textured(
            centerX - unit * 0.5f,
            centerY - unit * 0.75f,
            centerX + unit * 0.5f,
            centerY + unit * 0.75f,
            u0, v0, u1, v1,
            0xffffffff.toInt(),
            TEX_SURVEYOR or FLAG_CRITICAL,
        )
    }

    fun text(atlas: LumenUiAtlas, str: String, x: Float, y: Float, heightPx: Float, argb: Int, extraFlags: Int = 0) {
        textRun(atlas, str, 0, str.length, x, y, heightPx, argb, extraFlags)
    }

    // Centered, monospaced field action. Preserve the complete label without
    // changing the touch grid or allocating substrings on every pan.
    fun actionLabel(font:LumenUiAtlas, label:String, cx:Float, cy:Float, room:Float,
                    height:Float, tone:Int, flags:Int) {
        if (label.isEmpty() || room <= 0f || height <= 0f) return
        val advance = font.measureWidth("M", 1f)
        if (advance <= 0f) return
        val target = height * .30f
        val single = minOf(target, room / (advance * label.length))
        var cut = 0
        var longest = label.length
        if (single < height * .25f) {
            for (i in 1 until label.lastIndex) if (label[i] == ' ') {
                val count = maxOf(i, label.lastIndex-i)
                if (count < longest) {
                    cut = i
                    longest = count
                }
            }
        }
        if (cut == 0) {
            text(font, label, cx-label.length*advance*single*.5f, cy-single*.5f, single, tone, flags)
            return
        }
        val em = minOf(target, room / (advance*longest))
        // At five keys across a narrow phone, keep the price and its
        // unit legible. Reflow a three-word label only if all three lines
        // can be larger. The glyph count and the hit region are unchanged.
        if (room < height && em < height*.19f) {
            val first = label.indexOf(' ')
            val last = label.lastIndexOf(' ')
            if (first > 0 && last == first+2 && last < label.lastIndex &&
                label[first+1] in '0'..'9') {
                val middle = last-first-1
                val end = label.lastIndex-last
                val size = minOf(height*.22f, room/(advance*maxOf(first,middle,end)))
                if (size > em) {
                    val dx = advance*size*.5f
                    textRun(font,label,0,first,cx-first*dx,cy-size*1.66f,size,tone,flags)
                    textRun(font,label,first+1,last,cx-middle*dx,cy-size*.5f,size,tone,flags)
                    textRun(font,label,last+1,label.length,cx-end*dx,cy+size*.66f,size,tone,flags)
                    return
                }
            }
        }
        val half = advance*em*.5f
        textRun(font, label, 0, cut, cx-cut*half, cy-em*1.08f, em, tone, flags)
        textRun(font, label, cut+1, label.length, cx-(label.lastIndex-cut)*half, cy+em*.08f, em, tone, flags)
    }

    internal fun textRun(atlas:LumenUiAtlas, str:String, start:Int, end:Int,
                        x:Float, y:Float, heightPx:Float, argb:Int, extraFlags:Int) {
        if (start >= end || atlas.lineHeightPx <= 0f) return
        val s = heightPx / atlas.lineHeightPx
        var cx = x
        for (i in start until end) {
            val g = atlas.glyph(str[i])
            // A space advances the cursor, but its atlas cell is blank.
            if (str[i] != ' ' && g.w > 0f && g.h > 0f) {
                textured(cx, y, cx + g.w * s, y + g.h * s, g.u0, g.v0, g.u1, g.v1, argb, TEX_UI or extraFlags)
            }
            cx += g.advance * s
        }
    }

    // The entire star field shares three opacities. Both sides of a
    // transition stay warm through direction reversals. No global or
    // cross-surface resources. A fully populated pair takes 12,672 bytes.
    var starLimit=85
    private class StarSheet {
        var limit=0
        val words=FloatArray(99*16)
        var width=0
        var height=0
        var pixel=0f
        var tone=-1
        fun matches(w:Int,h:Int,s:Float,t:Int)=width==w && height==h && pixel==s && tone==t
    }
    private val night=Array(2){StarSheet()}
    private var nextSheet=0
    var starHits=0L
        private set
    var starBuilds=0L
        private set
    fun stars(viewW: Int, viewH: Int, scale: Float, visibility: Float) {
        val vis = visibility.coerceIn(0f, 1f)
        if (vis <= 0.01f) return
        val tone=((255*vis).toInt() shl 16) or ((0x77*vis).toInt() shl 8) or (0x88*vis).toInt()
        val start=count
        // Under pressure preserve the exact partial draw and drop accounting.
        val limit=starLimit.coerceIn(1,85)
        val quads=limit+2*((limit+12)/13)
        val fit=canFitScene(quads)
        if(fit) {
            for(i in 0..1) {
                val sheet=night[i]
                if(sheet.limit!=limit || !sheet.matches(viewW,viewH,scale,tone))continue
                sheet.words.copyInto(floats,start*16,0,quads*16)
                flags.fill(TEX_SOLID,start,start+quads)
                count+=quads
                attempted+=quads
                peak=max(peak,count)
                nextSheet=1-i
                starHits++
                return
            }
        }
        for (i in 0 until limit) {
            val a = sample(bits(i, 0, 173))
            val b = sample(bits(i, 7, 947))
            val q = sample(bits(i, 11, 349))
            val cluster = i >= 39
            val sx = viewW * (if (cluster) 0.36f + (a + b) * 0.32f else a)
            val sy = viewH * (if (cluster) 0.065f + q * q * 0.31f else b * 0.48f)
            val bright = i % 13 == 0
            val baseA = if (bright) 255 else if (cluster) 0x77 else 0x88
            val alpha = (baseA * vis).toInt().coerceIn(0, 255)
            val rgb = if (bright) 0xf2d9f7 else if (cluster) 0x9db2de else 0x8e83bd
            val col = (alpha shl 24) or rgb
            val r = scale * (if (bright) 1.35f else 0.45f + q * 0.45f)
            rect(sx - r, sy - r, sx + r, sy + r, col)
            if (bright) {
                rect(sx - 2f * scale, sy - 0.5f * scale, sx + 2f * scale, sy + 0.5f * scale, col)
                rect(sx - 0.5f * scale, sy - 2f * scale, sx + 0.5f * scale, sy + 2f * scale, col)
            }
        }
        if(fit) {
            val sheet=night[nextSheet]
            floats.copyInto(sheet.words,0,start*16,count*16)
            sheet.limit=limit
            sheet.width=viewW;sheet.height=viewH;sheet.pixel=scale;sheet.tone=tone
            nextSheet=1-nextSheet
            starBuilds++
        }
    }

    fun moon(cx: Float, cy: Float, unit: Float, daylight: Double) {
        val r = (unit * 1.45f).coerceAtLeast(18f)
        val alpha = (210 - (daylight * 115.0).toInt()).coerceIn(60, 225)
        rect(cx - r * 1.2f, cy - r * 1.2f, cx + r * 1.2f, cy + r * 1.2f, ((alpha / 4) shl 24) or 0xc4a4ec)
        rect(cx - r * 0.85f, cy - r * 0.85f, cx + r * 0.85f, cy + r * 0.85f, (alpha shl 24) or 0xefe3fa)
        rect(cx - r * 0.45f, cy - r * 0.65f, cx + r * 0.90f, cy + r * 0.65f, ((alpha * 3 / 4) shl 24) or 0x261a3f)
    }

    fun skyline(viewW: Int, viewH: Int, camX: Double, daylight: Float) {
        val hBase = viewH * 0.56f
        val cols = 28
        val step = viewW.toFloat() / cols.toFloat()
        val shift = ((camX * 2.5) % step.toDouble()).toFloat()
        val farRgb = if (daylight > 0.5f) 0x3b2f5d else 0x22193a
        val nearRgb = if (daylight > 0.5f) 0x2c2248 else 0x18122b
        for (i in -1..cols + 1) {
            val h1 = (0.08f + sample(bits(i + 100, 3, 991)) * 0.14f) * viewH
            val x0 = i * step - shift
            rect(x0, hBase - h1, x0 + step + 2f, viewH.toFloat(), (0xb0 shl 24) or farRgb)
            val h2 = (0.05f + sample(bits(i + 200, 9, 443)) * 0.09f) * viewH
            rect(x0, hBase + viewH * 0.06f - h2, x0 + step + 2f, viewH.toFloat(), (0xd8 shl 24) or nearRgb)
        }
    }

    fun rainStreak(x: Float, y: Float, dx: Float, dy: Float, thickness: Float, argb: Int) {
        // Approximate diagonal rain streak cleanly with 3 stepped segments (zero rotation overhead).
        val segs = 3
        for (s in 0 until segs) {
            val t0 = s.toFloat() / segs
            val t1 = (s + 1).toFloat() / segs
            val sx = x + dx * t0
            val sy = y + dy * t0
            val ex = x + dx * t1
            val ey = y + dy * t1
            rect(min(sx, ex) - thickness * 0.5f, min(sy, ey), max(sx, ex) + thickness * 0.5f, max(sy, ey) + 1f, argb)
        }
    }

    fun pixelDisc(cx: Float, cy: Float, r: Float, argb: Int) {
        rect(cx - r, cy - r * 0.7f, cx + r, cy + r * 0.7f, argb)
        rect(cx - r * 0.7f, cy - r, cx + r * 0.7f, cy + r, argb)
    }

    fun clampedFill(x0: Float, y0: Float, x1: Float, y1: Float, frac: Float, argb: Int) {
        val f = frac.coerceIn(0f, 1f)
        rect(x0, y0, x0 + (x1 - x0) * f, y1, argb)
    }

    private fun bits(x: Int, y: Int, s: Int): Int {
        var h = x * 0x1f123bb5 xor y * 0x159a55e5 xor s
        h = (h xor (h ushr 16)) * 0x45d9f3b
        h = (h xor (h ushr 16)) * 0x45d9f3b
        return h xor (h ushr 16)
    }

    private fun sample(h: Int): Float = ((h ushr 8) and 65535) / 65536f

    companion object {
        const val MAX_QUADS = 4096
        // One-time CPU arrays. Native allocates 4096 records per input plane.
        const val FIELD_BACK = 2048
        const val FIELD_FRONT = 4096
        const val HUD_RESERVE = 1024
        const val ENCOUNTER_RESERVE = 1536
        const val OUTFIT_RESERVE = 448
        const val CURSOR_RESERVE = 32
        const val TEX_SOLID = 0
        const val TEX_TERRAIN = 1
        const val TEX_SURVEYOR = 2
        const val TEX_UI = 3
        const val TEX_SCENE = 4
        const val FLAG_CRITICAL = 1 shl 8
        const val FX_EMISSIVE_GLOW = 1 shl 9
        const val FX_WATER_REFRACT = 1 shl 10
        const val FX_VOLUMETRIC_FOG = 1 shl 11
        const val FX_WEAPON_TRAIL = 1 shl 12
        const val FX_PARTICLE = 1 shl 13
    }
}
