package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.shamelessabyss.vesperwake.core.EidolithMoss
import com.shamelessabyss.vesperwake.core.PrismaAtlas
import com.shamelessabyss.vesperwake.core.Tile

/**
 * Rasterize the mathematical moss finish once per atlas mask and variation.
 * Compositing at native tile resolution makes the existing static chunk path
 * and its direct-draw overflow path consume exactly the same finished sprite.
 */
internal class EidolithTerrainFinish(private val atlas: SpriteAtlas) {
    private val side = EidolithMoss.SIDE
    private val mossStart = PrismaAtlas.terrainId(Tile.MOSS.ordinal, 0, 0)
    private val moss = arrayOfNulls<Bitmap>(48)
    private val overlays = arrayOfNulls<Bitmap>(EidolithMoss.VARIANTS)
    private val source = Rect(0, 0, side, side)
    private val destination = RectF()
    private val paint = Paint().apply { isAntiAlias = false; isFilterBitmap = false; isDither = false }

    init { require(side == PrismaAtlas.TILE_PIXELS) }

    fun draw(c: Canvas, id: Int, left: Float, top: Float, right: Float, bottom: Float) {
        val mossId = id - mossStart
        if (mossId !in moss.indices || ((mossId / EidolithMoss.VARIANTS) and PrismaAtlas.NORTH) != 0) {
            atlas.terrain(c, id, left, top, right, bottom)
            return
        }
        val bitmap = moss[mossId] ?: composite(id, mossId % EidolithMoss.VARIANTS)
            .also { moss[mossId] = it }
        destination.set(left, top, right, bottom)
        c.drawBitmap(bitmap, source, destination, paint)
    }

    private fun composite(id: Int, variant: Int): Bitmap {
        val overlay = overlays[variant] ?: Bitmap.createBitmap(
            EidolithMoss.pixels(variant), side, side, Bitmap.Config.ARGB_8888
        ).apply { density = Bitmap.DENSITY_NONE }.also { overlays[variant] = it }
        return Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            .apply {
                density = Bitmap.DENSITY_NONE
                val target = Canvas(this)
                atlas.terrain(target, id, 0f, 0f, side.toFloat(), side.toFloat())
                target.drawBitmap(overlay, 0f, 0f, paint)
            }
    }

    /** Hardware Canvas may still reference an old display list, so do not recycle here. */
    fun close() { moss.fill(null); overlays.fill(null) }
}
