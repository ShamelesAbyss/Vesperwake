// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/**
 * GATE 3: Reusable LUMEN Vulkan overlay menu & hit-test framework.
 * Zero Android AlertDialog / Canvas / View painting. Uses one layout revision for both
 * visible LUMEN quads (`kQuadFlagCritical = 1 shl 8`) and touch/Back hit regions.
 */
internal class LumenOverlayMenu {
    data class Button(
        val id: String,
        val label: String,
        val x0: Float,
        val y0: Float,
        val x1: Float,
        val y1: Float,
        val accent: Boolean = false,
        val onClick: () -> Unit,
    )

    var title: String = ""
        private set
    var subtitle: String = ""
        private set
    var isOpen: Boolean = false
        private set
    var onDismiss: (() -> Unit)? = null

    private val buttons = ArrayList<Button>(16)

    fun open(
        title: String,
        subtitle: String = "",
        entries: List<Triple<String, Boolean, () -> Unit>>,
        dismiss: (() -> Unit)? = null,
    ) {
        this.title = title
        this.subtitle = subtitle
        this.onDismiss = dismiss
        buttons.clear()
        for ((idx, e) in entries.withIndex()) {
            buttons.add(Button("b$idx", e.first, 0f, 0f, 0f, 0f, e.second, e.third))
        }
        isOpen = true
    }

    fun close() {
        isOpen = false
        buttons.clear()
        val d = onDismiss
        onDismiss = null
        d?.invoke()
    }

    fun handleTap(tx: Float, ty: Float): Boolean {
        if (!isOpen) return false
        for (i in buttons.indices) {
            val b = buttons[i]
            if (tx in b.x0..b.x1 && ty in b.y0..b.y1) {
                b.onClick.invoke()
                return true
            }
        }
        return true // swallow taps behind open modal so world behind never mines/places!
    }

    fun encode(batch: LumenQuadBatch, atlas: LumenUiAtlas?, viewW: Int, viewH: Int, scale: Float) {
        if (!isOpen) return
        val w = viewW.toFloat()
        val h = viewH.toFloat()
        val crit = LumenQuadBatch.FLAG_CRITICAL
        // Dim scrim over world
        batch.rect(0f, 0f, w, h, 0xaa0b0714.toInt(), crit)

        val panelW = (w * 0.80f).coerceIn(260f * scale, 520f * scale)
        val rowH = 42f * scale
        val gap = 8f * scale
        val headerH = if (subtitle.isNotEmpty()) 68f * scale else 48f * scale
        val panelH = (headerH + buttons.size * (rowH + gap) + 18f * scale).coerceAtMost(h * 0.88f)
        val px0 = (w - panelW) * 0.5f
        val py0 = (h - panelH) * 0.5f
        val px1 = px0 + panelW
        val py1 = py0 + panelH

        batch.panel(px0, py0, px1, py1, 0xf01c1330.toInt(), 0xffc8a2e6.toInt(), (2f * scale).coerceAtLeast(2f), crit)
        if (atlas != null) {
            batch.text(atlas, title.take(40), px0 + 16f * scale, py0 + 14f * scale, 18f * scale, 0xfff8eefa.toInt(), crit)
            if (subtitle.isNotEmpty()) {
                batch.text(atlas, subtitle.take(56), px0 + 16f * scale, py0 + 38f * scale, 12f * scale, 0xffd2bfe6.toInt(), crit)
            }
        }

        var cy = py0 + headerH
        for (i in buttons.indices) {
            val b = buttons[i]
            val bx0 = px0 + 14f * scale
            val bx1 = px1 - 14f * scale
            val by0 = cy
            val by1 = cy + rowH
            buttons[i] = b.copy(x0 = bx0, y0 = by0, x1 = bx1, y1 = by1)
            val fill = if (b.accent) 0xff3b275c.toInt() else 0xff281b40.toInt()
            val border = if (b.accent) 0xffe4c2ff.toInt() else 0xff9172b5.toInt()
            batch.panel(bx0, by0, bx1, by1, fill, border, scale.coerceAtLeast(1f), crit)
            if (atlas != null) {
                val th = 14f * scale
                val tw = atlas.measureWidth(b.label, th)
                batch.text(atlas, b.label, bx0 + ((bx1 - bx0 - tw) * 0.5f).coerceAtLeast(8f), by0 + (rowH - th) * 0.5f, th, 0xfff5ecfa.toInt(), crit)
            }
            cy += rowH + gap
        }
    }
}
