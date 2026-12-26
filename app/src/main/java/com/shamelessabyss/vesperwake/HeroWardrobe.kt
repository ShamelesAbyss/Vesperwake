// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.shamelessabyss.vesperwake.core.PrismaAtlas
import com.shamelessabyss.vesperwake.core.WorldCreation
import com.shamelessabyss.vesperwake.core.WorldCreationStatus
import com.shamelessabyss.vesperwake.core.WorldSlot
import com.shamelessabyss.vesperwake.core.SlotDirectory
import com.shamelessabyss.vesperwake.core.SlotState
import java.io.DataInputStream
import java.io.File
import java.util.UUID

/** A null Hero here is an explicit Surveyor, independent of the roster default. */
internal data class ExpeditionHero(val hero:HeroIdentity?)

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
    fun eligible(hero:HeroIdentity)=!bound(hero.id) && !retired(hero.id) && read(hero.id.toString())==hero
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
        val file=File(files,slot.basename)
        if(!java.nio.file.Files.isRegularFile(file.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS))return null
        DataInputStream(file.inputStream()).use { HeroIdentity.binding(it) }
    }.getOrNull()

    // Only WorldLane changes oath records. On a crash after the reservation
    // but before publication, the claim can be released on a confirmed empty
    // slot. A conflicting world or failed verification never unlocks an ID.
    fun reserve(slot:WorldSlot,hero:HeroIdentity,world:UUID,selection:ExpeditionHero?=null):Boolean {
        val requested=if(selection==null)chosen else selection.hero
        if(requested!=hero || !eligible(hero) || world==hero.id || slot==WorldSlot.LEGACY) return false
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
    // Require both directions of the local ledger to be clear. Rust also
    // checks the actual committed snapshot for living, fallen and inherited oaths.
    fun archiveId(item:WorldListing):UUID? {
        val binding=item.binding?.takeIf { it.startsWith("continental/") } ?: return null
        val world=binding.split('/').getOrNull(2) ?: return null
        if(item.deleted || listing(item.slot).let { it.deleted || it.binding!=binding || it.name!=item.name } ||
            store.contains("pending."+item.slot.name) || store.contains("oathHero."+world))return null
        if(store.all.any { (key,value) -> value==world && (key.startsWith("oath.") ||
                key.startsWith("retired.") || key.startsWith("pending.")) })return null
        return UUID.fromString(world)
    }
    fun record(slot:WorldSlot,oath:HeroOath):Boolean {
        val world=oath.world.toString()
        val id=oath.hero.toString()
        if(!HeroIdentity.matchesOath(header(slot),oath.world)) return false
        if(store.getString("oath."+id,world)!=world || store.getString("oathHero."+world,id)!=id ||
            (!oath.retired && retired(oath.hero))) return false
        val edit=store.edit().putString("oath."+id,world).putString("oathHero."+world,id)
        if(store.getString("pending."+slot.name,null)==world) edit.remove("pending."+slot.name)
        if(oath.retired) edit.putString("retired."+id,world)
        return edit.commit()
    }

    // Run on WorldLane after the slot publisher has verified the exact bytes.
    // This never enables a world to load or changes the publisher's receipt.
    fun displayName(slot:WorldSlot):String = runCatching {
        val tag=store.getString("name."+slot.name,null) ?: return slot.displayName
        HeroIdentity.worldName(header(slot),tag)?.let { slot.displayName+" · "+it }
    }.getOrNull() ?: slot.displayName

    // Directory search reads only the identity prefix. The full save is still
    // validated on WorldLane for every displayed page and before any change.
    fun listing(slot:WorldSlot):WorldListing {
        val binding=header(slot)
        val name=HeroIdentity.worldName(binding,store.getString("name."+slot.name,null))
        val deleted=binding!=null && store.getString("deleted."+slot.name,null)==binding
        val clock=VisitClock.read(binding,store.getString("visit."+slot.name,null))
        return WorldListing(slot,binding,name,deleted,File(files,slot.basename).lastModified(),clock)
    }

    fun credit(item:WorldListing,elapsedMs:Long) {
        val id=item.binding ?: return
        if(elapsedMs<=0 || item.deleted)return
        val update=item.visit.add(System.currentTimeMillis(),elapsedMs)
        store.edit().putString("visit."+item.slot.name,update.encode(id)).apply()
    }

    // Keep every save generation and oath in place. A removed world still
    // occupies its slot. A different world cannot inherit its removal marker.
    fun revise(item:WorldListing,active:WorldSlot,name:String?=null,deleted:Boolean=item.deleted):Boolean {
        val slot=item.slot
        val identity=item.binding ?: return false
        if(item!=listing(slot))return false
        // A later damaged or interrupted save must still be returnable to
        // the normal recovery list. Restoring only clears its own marker.
        val restoring=item.deleted && !deleted && name==null
        if(!restoring && SlotDirectory(files.toPath()).open(slot).state!=SlotState.READY) return false
        val key:String
        val value:String?
        if(name!=null) {
            if(item.deleted || deleted || (name.isNotBlank() && !HeroIdentity.validName(name))) return false
            key="name."+slot.name
            value=if(name.isBlank())null else "$identity|$name"
        } else {
            if(deleted==item.deleted || (deleted && active==slot)) return false
            key="deleted."+slot.name
            value=if(deleted)identity else null
        }
        val previous=store.getString(key,null)
        if(store.edit().putString(key,value).commit() && store.getString(key,null)==value) return true
        // Android updates the in-memory map even if persistence fails.
        store.edit().putString(key,previous).commit()
        return false
    }

    fun assign(made:WorldCreation?,name:String="",selection:ExpeditionHero?=null) {
        if(made==null || made.status!=WorldCreationStatus.CREATED) return
        val slot=made.opening.slot
        val identity=header(slot)
        val world=identity?.split('/')?.getOrNull(2)
        val selected=if(selection==null) chosen else selection.hero?.takeIf(::eligible)
        val hero=world?.let { read(store.getString("oathHero."+it,null)) } ?: selected
        val edit=store.edit()
        edit.remove("deleted."+slot.name)
        if(identity!=null)edit.putString("visit."+slot.name,
            VisitClock(created=System.currentTimeMillis()).encode(identity))
        else edit.remove("visit."+slot.name)
        if(identity!=null && HeroIdentity.validName(name))edit.putString("name."+slot.name,"$identity|$name")
        else edit.remove("name."+slot.name)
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

// Device-local dates. An older save with no record gets no invented birthday.
internal data class VisitClock(val created:Long=0,val last:Long=0,val activeMs:Long=0) {
    fun encode(id:String)="$id|$created|$last|$activeMs"
    fun add(now:Long,ms:Long):VisitClock =
        if(ms<=0 || now<=0 || ms>Long.MAX_VALUE-activeMs)this
        else copy(last=now,activeMs=activeMs+ms)
    companion object {
        fun read(id:String?,stored:String?):VisitClock {
            if(id==null || stored==null || stored.length>200)return VisitClock()
            val a=stored.split('|')
            if(a.size!=4 || a[0]!=id)return VisitClock()
            val times=(1..3).map { a[it].toLongOrNull()?.takeIf { value->value>=0 } ?: return VisitClock() }
            return VisitClock(times[0],times[1],times[2])
        }
    }
}

internal data class WorldListing(val slot:WorldSlot,val binding:String?,val name:String?,
                                 val deleted:Boolean,val saved:Long,val visit:VisitClock=VisitClock()) {
    val caption get()=slot.displayName+if(name==null) "" else " · $name"
    val seed get()=binding?.split('/')?.getOrNull(if(binding.startsWith("classic/"))1 else 3)
    fun matches(text:String)=caption.contains(text,true) || seed?.contains(text)==true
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
        if(hero==null && portraitOnly) return base
        val px=IntArray(32*48)
        if(portraitOnly && hero!=null) {
            val r=PrismaAtlas.surveyor(0)
            base.getPixels(px,0,32,r.left,r.top,32,48)
            HeroPixels.tailor(px,0,hero)
            return Bitmap.createBitmap(px,32,48,Bitmap.Config.ARGB_8888)
        }
        val sheet=base.copy(Bitmap.Config.ARGB_8888,true) ?: return base
        if(sheet.width==PrismaAtlas.SURVEYOR_WIDTH && sheet.height==PrismaAtlas.SURVEYOR_HEIGHT &&
            PrismaAtlas.SURVEYOR_COUNT==24) {
            sheet.setPixels(BlightSheet.pixels,0,BlightSheet.WIDTH,BlightSheet.X,BlightSheet.Y,
                BlightSheet.WIDTH,BlightSheet.HEIGHT)
        }
        if(hero==null) return sheet
        for(frame in 0 until PrismaAtlas.SURVEYOR_COUNT) {
            val r=PrismaAtlas.surveyor(frame)
            base.getPixels(px,0,32,r.left,r.top,32,48)
            HeroPixels.tailor(px,frame,hero)
            sheet.setPixels(px,0,32,r.left,r.top,32,48)
        }
        return sheet
    }
}
