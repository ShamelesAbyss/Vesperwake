// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import com.shamelessabyss.vesperwake.core.PrismaAtlas
import com.shamelessabyss.vesperwake.core.SurveyorAnimation
import com.shamelessabyss.vesperwake.core.WorldCreation
import com.shamelessabyss.vesperwake.core.WorldCreationStatus
import com.shamelessabyss.vesperwake.core.WorldSlot
import java.io.DataInputStream
import java.io.File

/** Decorative identity follows only newly created expeditions. No rewrite on
 * import, restore, failed creation or load. Fallback is the shipped Surveyor. */
internal class HeroWardrobe(context:Context) {
    private val app=context.applicationContext
    private val store=app.getSharedPreferences("vesper_hero_style_v1",Context.MODE_PRIVATE)
    private fun read(id:String?):HeroIdentity? {
        if(id==null) return null
        val value=store.getString("hero.$id",null) ?: return null
        return HeroIdentity.decode(id,value)
    }
    fun list():List<HeroIdentity> = store.all.mapNotNull { (k,v) ->
        if(k.startsWith("hero.") && v is String) HeroIdentity.decode(k.drop(5),v) else null
    }.sortedBy { it.name.lowercase() }
    val chosen get()=runCatching { read(store.getString("chosen",null)) }.getOrNull()
    val last get()=runCatching { store.getString("last",null) }.getOrNull()
    fun choose(hero:HeroIdentity?) {
        val edit=store.edit()
        if(hero!=null) {
            require(HeroIdentity.decode(hero.id.toString(),hero.encode())==hero)
            edit.putString("hero."+hero.id,hero.encode())
        }
        edit.putString("chosen",hero?.id?.toString()).apply()
    }
    private fun header(slot:WorldSlot):String? = runCatching {
        DataInputStream(File(app.filesDir,slot.basename).inputStream()).use { HeroIdentity.binding(it) }
    }.getOrNull()

    // Run on WorldLane after the slot publisher has verified the exact bytes.
    // This never enables a world to load or changes the publisher's receipt.
    fun assign(made:WorldCreation?) {
        if(made==null || made.status!=WorldCreationStatus.CREATED) return
        val slot=made.opening.slot
        val identity=header(slot)
        val hero=chosen
        val edit=store.edit()
        if(identity==null || hero==null) {
            edit.remove("world."+slot.name)
        } else {
            edit.putString("world."+slot.name,identity+"|"+hero.id)
        }
        edit.apply()
    }
    // Bounded to the 16 or 33 immutable prefix bytes on customized slots.
    // Missing or mismatched metadata leaves the original appearance intact.
    fun assigned(slot:WorldSlot):HeroIdentity? = runCatching {
        val value=store.getString("world."+slot.name,null) ?: return null
        if(value.substringBefore('|')!=header(slot)) return null
        read(value.substringAfter('|'))
    }.getOrNull()

    fun played(hero:HeroIdentity) {
        store.edit().putString("last",hero.id.toString()).apply()
    }
}

/** Both the chooser and the Vulkan binding use these exact source pixels. */
internal object HeroAtlas {
    fun base(context:Context):Bitmap? = runCatching {
        val opts=BitmapFactory.Options().apply { inScaled=false; inPreferredConfig=Bitmap.Config.ARGB_8888 }
        context.assets.open(PrismaAtlas.SURVEYOR_ASSET).use {
            BitmapFactory.decodeStream(it,null,opts)
        }?.takeIf { it.width==PrismaAtlas.SURVEYOR_WIDTH && it.height==PrismaAtlas.SURVEYOR_HEIGHT }
    }.getOrNull()
    fun dress(base:Bitmap,hero:HeroIdentity?,portraitOnly:Boolean=false):Bitmap {
        if(hero==null) return base
        val px=IntArray(32*48)
        if(portraitOnly) {
            val r=PrismaAtlas.surveyor(0)
            base.getPixels(px,0,32,r.left,r.top,32,48)
            HeroPixels.tailor(px,0,hero)
            return Bitmap.createBitmap(px,32,48,Bitmap.Config.ARGB_8888)
        }
        val sheet=base.copy(Bitmap.Config.ARGB_8888,true) ?: return base
        for(frame in 0 until PrismaAtlas.SURVEYOR_COUNT) {
            val r=PrismaAtlas.surveyor(frame)
            base.getPixels(px,0,32,r.left,r.top,32,48)
            HeroPixels.tailor(px,frame,hero)
            sheet.setPixels(px,0,32,r.left,r.top,32,48)
        }
        return sheet
    }
}

internal class HeroPreview(context:Context,private val base:Bitmap?,private val still:Boolean=false):View(context) {
    private val paint=Paint().apply { isFilterBitmap=false }
    private val src=Rect()
    private val dst=Rect()
    private var sheet:Bitmap?=null
    private val motion=!still && runCatching {
        Settings.Global.getFloat(context.contentResolver,Settings.Global.ANIMATOR_DURATION_SCALE,1f)>0
    }.getOrDefault(false)
    var running=false
        set(value) { field=value; invalidate() }
    init {
        background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xff191932.toInt(),0xff372955.toInt(),0xff1a1427.toInt())).apply {
            cornerRadius=12f*resources.displayMetrics.density
        }
    }
    fun show(hero:HeroIdentity?) {
        contentDescription=hero?.name?.ifBlank { "New Hero" } ?: "Saltglass Surveyor"
        sheet=base?.let { HeroAtlas.dress(it,hero,still) }
        invalidate()
    }
    override fun onDraw(c:Canvas) {
        val bitmap=sheet ?: return
        val frame=SurveyorAnimation.frame(SystemClock.uptimeMillis()*60/1000,running,false,false,motion)
        val r=PrismaAtlas.surveyor(frame)
        val size=minOf(width/36,height/52).coerceAtLeast(1)
        val x=width/2
        val y=height/2
        val d=resources.displayMetrics.density
        paint.color=0xff79648d.toInt()
        paint.style=Paint.Style.STROKE
        paint.strokeWidth=d
        c.drawCircle(x.toFloat(),y-4f*size,15f*size,paint)
        paint.color=0xffdeaf72.toInt()
        c.drawLine(x-12f*size,y+22f*size,x+12f*size,y+22f*size,paint)
        paint.style=Paint.Style.FILL
        paint.color=Color.WHITE
        if(still && bitmap.width==r.width) src.set(0,0,r.width,r.height)
        else src.set(r.left,r.top,r.left+r.width,r.top+r.height)
        dst.set(x-16*size,y-24*size,x+16*size,y+24*size)
        c.drawBitmap(bitmap,src,dst,paint)
        if(motion && isShown && hasWindowFocus()) postInvalidateDelayed(if(running) 50L else 150L)
    }
    override fun onWindowFocusChanged(hasWindowFocus:Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if(hasWindowFocus) invalidate()
    }
}
