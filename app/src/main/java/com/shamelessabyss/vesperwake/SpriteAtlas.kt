package com.shamelessabyss.vesperwake

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.shamelessabyss.vesperwake.core.PrismaAtlas

/** Original source-resolution RGBA textures; Canvas fallback, NOT a GPU mesh batcher. */
internal class SpriteAtlas(assets:AssetManager):AutoCloseable {
    private val paint=Paint().apply { isAntiAlias=false; isFilterBitmap=false; isDither=false }
    private val target=RectF()
    private val textures=linkedMapOf<String,Bitmap>()
    private val terrainRects=Array(PrismaAtlas.TERRAIN_COUNT) { id ->
        PrismaAtlas.terrain(id).let { Rect(it.left,it.top,it.left+it.width,it.top+it.height) }
    }
    private val surveyorRects=Array(PrismaAtlas.SURVEYOR_COUNT) { id ->
        PrismaAtlas.surveyor(id).let { Rect(it.left,it.top,it.left+it.width,it.top+it.height) }
    }
    private var closed=false
    val textureNames:Set<String> get()=textures.keys.toSet()
    val decodedBytes:Long get()=textures.values.sumOf { it.allocationByteCount.toLong() }
    init {
        textures[PrismaAtlas.TERRAIN_ASSET]=decode(assets,PrismaAtlas.TERRAIN_ASSET,
            PrismaAtlas.TERRAIN_WIDTH,PrismaAtlas.TERRAIN_HEIGHT)
        textures[PrismaAtlas.SURVEYOR_ASSET]=decode(assets,PrismaAtlas.SURVEYOR_ASSET,
            PrismaAtlas.SURVEYOR_WIDTH,PrismaAtlas.SURVEYOR_HEIGHT)
    }
    private fun decode(assets:AssetManager,path:String,width:Int,height:Int):Bitmap {
        val options=BitmapFactory.Options().apply {
            inScaled=false; inPreferredConfig=Bitmap.Config.ARGB_8888
        }
        val bitmap=assets.open(path).use { BitmapFactory.decodeStream(it,null,options) }
            ?: throw IllegalArgumentException("Cannot decode PRISMA texture $path")
        require(bitmap.width==width && bitmap.height==height) { "PRISMA atlas dimensions differ from registry: $path" }
        bitmap.density=Bitmap.DENSITY_NONE
        return bitmap
    }
    fun terrain(c:Canvas,id:Int,left:Float,top:Float,right:Float,bottom:Float) {
        check(!closed); require(id in terrainRects.indices)
        target.set(left,top,right,bottom)
        c.drawBitmap(checkNotNull(textures[PrismaAtlas.TERRAIN_ASSET]),terrainRects[id],target,paint)
    }
    /** Unit remains one gameplay tile. Sprite anchor matches FieldArt's existing center. */
    fun surveyor(c:Canvas,frame:Int,x:Float,y:Float,unit:Float,facingLeft:Boolean) {
        check(!closed); require(frame in surveyorRects.indices)
        if(!unit.isFinite() || unit<=0f) return
        val save=c.save()
        if(facingLeft) { c.translate(x*2,0f); c.scale(-1f,1f) }
        target.set(x-unit*.5f,y-unit*.75f,x+unit*.5f,y+unit*.75f)
        c.drawBitmap(checkNotNull(textures[PrismaAtlas.SURVEYOR_ASSET]),surveyorRects[frame],target,paint)
        c.restoreToCount(save)
    }
    override fun close() {
        closed=true
        // A hardware Canvas can still retain the bitmap in a pending display list.
        // Drop ownership and let Android release safely; never recycle an in-flight texture.
        textures.clear()
    }
}
