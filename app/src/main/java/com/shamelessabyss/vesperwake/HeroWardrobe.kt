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
import java.util.UUID

/** Slot cosmetics and the device-local mirror of Rust's retirement ledger. */
internal class HeroWardrobe(private val files:File,private val store:android.content.SharedPreferences) {
    constructor(context:Context):this(context.applicationContext.filesDir,
        context.applicationContext.getSharedPreferences("vesper_hero_style_v1",Context.MODE_PRIVATE))
    private fun read(id:String?):HeroIdentity? {
        if(id==null) return null
        val value=store.getString("hero.$id",null) ?: return null
        return HeroIdentity.decode(id,value)
    }
    fun list():List<HeroIdentity> = store.all.mapNotNull { (k,v) ->
        if(k.startsWith("hero.") && v is String) HeroIdentity.decode(k.drop(5),v) else null
    }.sortedBy { it.name.lowercase() }
    // Claim the UUID before publishing the new slot. Another world can never
    // reselect even a living oath Hero while a death checkpoint is pending.
    fun bound(id:UUID)=store.contains("oath."+id)
    fun retired(id:UUID)=store.contains("retired."+id)
    val chosen get()=runCatching {
        read(store.getString("chosen",null))?.takeUnless { bound(it.id) || retired(it.id) }
    }.getOrNull()
    val last get()=runCatching { store.getString("last",null) }.getOrNull()
    fun choose(hero:HeroIdentity?) {
        val edit=store.edit()
        if(hero!=null) {
            if(bound(hero.id) || retired(hero.id)) return
            require(HeroIdentity.decode(hero.id.toString(),hero.encode())==hero)
            edit.putString("hero."+hero.id,hero.encode())
        }
        edit.putString("chosen",hero?.id?.toString()).apply()
    }
    private fun header(slot:WorldSlot):String? = runCatching {
        DataInputStream(File(files,slot.basename).inputStream()).use { HeroIdentity.binding(it) }
    }.getOrNull()

    // Only WorldLane changes oath records. On a crash after the reservation
    // but before publication, the claim can be released on a confirmed empty
    // slot. A conflicting world or failed verification never unlocks an ID.
    fun reserve(slot:WorldSlot,hero:HeroIdentity,world:UUID):Boolean {
        if(chosen!=hero || world==hero.id || slot==WorldSlot.LEGACY) return false
        return store.edit().putString("oath."+hero.id,world.toString())
            .putString("oathHero."+world,hero.id.toString())
            .putString("pending."+slot.name,world.toString()).commit()
    }
    fun releaseVacant(slot:WorldSlot){
        val world=store.getString("pending."+slot.name,null) ?: return
        val id=store.getString("oathHero."+world,null) ?: return
        if(store.getString("oath."+id,null)!=world || store.contains("retired."+id)) return
        store.edit().remove("pending."+slot.name).remove("oath."+id).remove("oathHero."+world).commit()
    }
    fun ordinary(slot:WorldSlot):Boolean {
        val world=header(slot)?.split('/')?.getOrNull(2) ?: return true
        return !store.contains("oathHero."+world)
    }
    fun record(slot:WorldSlot,oath:HeroOath):Boolean {
        val world=oath.world.toString()
        val id=oath.hero.toString()
        if(header(slot)?.startsWith("continental/2/$world/")!=true) return false
        if(store.getString("oath."+id,world)!=world || store.getString("oathHero."+world,id)!=id ||
            (!oath.retired && retired(oath.hero))) return false
        val edit=store.edit().putString("oath."+id,world).putString("oathHero."+world,id)
        if(store.getString("pending."+slot.name,null)==world) edit.remove("pending."+slot.name)
        if(oath.retired) edit.putString("retired."+id,world)
        return edit.commit()
    }

    // Run on WorldLane after the slot publisher has verified the exact bytes.
    // This never enables a world to load or changes the publisher's receipt.
    fun assign(made:WorldCreation?) {
        if(made==null || made.status!=WorldCreationStatus.CREATED) return
        val slot=made.opening.slot
        val identity=header(slot)
        val world=identity?.split('/')?.getOrNull(2)
        val hero=world?.let { read(store.getString("oathHero."+it,null)) } ?: chosen
        val edit=store.edit()
        if(identity==null || hero==null) {
            edit.remove("world."+slot.name)
        } else {
            edit.putString("world."+slot.name,identity+"|"+hero.id)
        }
        if(world!=null && store.getString("pending."+slot.name,null)==world){
            edit.remove("pending."+slot.name).commit()
        } else edit.apply()
    }
    // Bounded to the 16 or 33 immutable prefix bytes on customized slots.
    // Missing or mismatched metadata leaves the original appearance intact.
    fun assigned(slot:WorldSlot):HeroIdentity? = runCatching {
        val identity=header(slot) ?: return null
        val world=identity.split('/').getOrNull(2)
        val oathId=world?.let {store.getString("oathHero."+it,null)}
        val value=store.getString("world."+slot.name,null)
        val id=oathId ?: value?.takeIf { it.substringBefore('|')==identity }?.substringAfter('|')
        read(id)?.takeUnless {retired(it.id) || bound(it.id) && (oathId!=id || store.getString("oath."+id,null)!=world)}
    }.getOrNull()

    fun played(hero:HeroIdentity) {
        if(retired(hero.id)) return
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
