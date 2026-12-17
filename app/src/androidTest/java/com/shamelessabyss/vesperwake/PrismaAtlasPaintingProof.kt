package com.shamelessabyss.vesperwake

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import com.shamelessabyss.vesperwake.core.OreVisibility
import com.shamelessabyss.vesperwake.core.PrismaTerrainBuffer
import com.shamelessabyss.vesperwake.core.PrismaVisibilityMask
import com.shamelessabyss.vesperwake.core.SurveyorAnimation
import com.shamelessabyss.vesperwake.core.SurveyorFlight
import com.shamelessabyss.vesperwake.core.Tile

/** Detached Android Canvas and packaged assets, not a frame-rate measurement. */
internal fun verifyPrismaAtlasPainting(assets:AssetManager) = SpriteAtlas(assets).use { atlas ->
    val source=assets.open("prisma/surveyor_atlas.png").use {
        checkNotNull(BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply {
            inScaled=false; inPreferredConfig=Bitmap.Config.ARGB_8888
        })).apply { density=Bitmap.DENSITY_NONE }
    }
    val actual=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888)
    val expected=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888)
    val art=FieldArt(atlas)
    val canvas=Canvas(actual)
    val model=Canvas(expected)
    val paint=Paint().apply { isFilterBitmap=false; isDither=false }
    val target=Rect(16,8,48,56)
    try {
        fun verify(index:Int,pose:SurveyorFlight.Pose,airborne:Boolean,animate:Boolean,age:Int=0) {
            actual.eraseColor(0); expected.eraseColor(0)
            art.surveyorAnimation(7L,false,airborne,animate=animate,flight=pose,landingAge=age)
            val saved=canvas.saveCount
            art.surveyor(canvas,32f,32f,32f,false)
            check(canvas.saveCount==saved)
            // Independent layout reference: 9 columns, 32×48 content, 2px extrusion.
            val sx=(index%9)*36+2; val sy=(index/9)*52+2
            model.drawBitmap(source,Rect(sx,sy,sx+32,sy+48),target,paint)
            check(actual.sameAs(expected)) { "Atlas pixels differ from cell $index ($pose, animated=$animate, age=$age)" }
        }
        val rise=SurveyorFlight.Pose.RISE
        val fall=SurveyorFlight.Pose.FALL
        val land=SurveyorFlight.Pose.LAND
        verify(19,rise,true,true); verify(18,rise,true,false)
        verify(21,fall,true,true); verify(20,fall,true,false)
        verify(23,land,false,true,5); verify(22,land,false,false,5)
        verify(0,SurveyorAnimation.flightForContext(land,false),false,false,5)
        verify(12,SurveyorAnimation.flightForContext(rise,false),true,false)
    } finally { source.recycle(); actual.recycle(); expected.recycle() }

    val buffer=PrismaTerrainBuffer()
    val warmed=TerrainSpritePainter(atlas)
    val bitmap=Bitmap.createBitmap(192,192,Bitmap.Config.ARGB_8888)
    val terrain=Canvas(bitmap)
    val air=2*8+3; val ore=3*8+3
    val cells=IntArray(64) { Tile.STONE.ordinal }.apply {
        this[air]=Tile.AIR.ordinal; this[ore]=Tile.LUMEN.ordinal
    }
    val appearance=ByteArray(64)
    val light=PrismaVisibilityMask(BooleanArray(64).apply { this[air]=true })
    try {
        fun pixels(painter:TerrainSpritePainter,input:IntArray):IntArray {
            bitmap.eraseColor(0)
            painter.draw(terrain,input,8,8,0,0,0f,0f,24f,visibility=light)
            return IntArray(192*192).also { bitmap.getPixels(it,0,192,0,0,192,192) }
        }
        fun cold(tile:Tile):IntArray=TerrainSpritePainter(atlas).use { painter ->
            pixels(painter,cells.copyOf().apply { this[ore]=tile.ordinal })
        }
        val stone=cold(Tile.STONE); val lumen=cold(Tile.LUMEN); val earth=cold(Tile.EARTH)
        check(!stone.contentEquals(lumen) && !stone.contentEquals(earth) && !earth.contentEquals(lumen))
        val scratch=buffer.prepare(cells,appearance)
        check(pixels(warmed,scratch).contentEquals(stone))
        check(pixels(warmed,scratch).contentEquals(stone) && warmed.frameCacheHits==1)
        appearance[ore]=OreVisibility.NATURAL
        check(buffer.prepare(cells,appearance)===scratch)
        check(pixels(warmed,scratch).contentEquals(lumen) && warmed.frameCacheMisses==1)
        appearance[ore]=OreVisibility.HIDDEN
        check(buffer.prepare(cells,appearance)===scratch)
        check(pixels(warmed,scratch).contentEquals(stone) && warmed.frameCacheMisses==1)
        cells[ore]=Tile.EARTH.ordinal
        check(buffer.prepare(cells,appearance)===scratch)
        check(pixels(warmed,scratch).contentEquals(earth) && warmed.frameCacheMisses==1)
    } finally { warmed.close(); bitmap.recycle() }
}
