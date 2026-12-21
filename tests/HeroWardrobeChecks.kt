// SPDX-License-Identifier: Apache-2.0
// Host JVM test. Run with HeroIdentity, HeroWardrobe, android.jar and core.jar.
package com.shamelessabyss.vesperwake

import android.content.SharedPreferences
import com.shamelessabyss.vesperwake.core.*
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.UUID

// Exercise the production persistence policy across instances without
// constructing an Android Activity or opening anyone's actual preferences.
private fun store(data:MutableMap<String,String>):SharedPreferences {
    val api=SharedPreferences::class.java
    return Proxy.newProxyInstance(api.classLoader,arrayOf(api)){ _,m,a ->
        when(m.name){
            "contains" -> data.containsKey(a[0])
            "getString" -> data[a[0]] ?: a[1]
            "getAll" -> data.toMap()
            "edit" -> {
                val pending=data.toMutableMap()
                Proxy.newProxyInstance(api.classLoader,arrayOf(SharedPreferences.Editor::class.java)){e,change,args->
                    when(change.name){
                        "putString" -> { val value=args[1] as String?
                            val k=args[0] as String
                            if(value==null) pending.remove(k) else pending[k]=value
                            e
                        }
                        "remove" -> {pending.remove(args[0] as String);e}
                        "commit","apply" -> {data.clear();data.putAll(pending);true}
                        else -> error(change.name)
                    }
                }
            }
            else -> error(m.name)
        }
    } as SharedPreferences
}

object HeroWardrobeChecks {
    @JvmStatic fun main(args:Array<String>){
        val directory=Files.createTempDirectory("oath-check").toFile()
        val entries=mutableMapOf<String,String>()
        val dead=IntArray(28).apply { this[3]=168; this[27]=64 }
        val panel=RootsPanel(3,dead,IntArray(0),IntArray(0))
        check(panel.title=="Hero retired" && panel.label(6)=="New scout" && panel.status.contains("Surveyor"))
        dead[27]=0
        check(panel.title!="Hero retired")
        dead[27]=64 or 16
        check(panel.status.contains("No safe landing"))
        fun book()=HeroWardrobe(directory,store(entries))
        fun created(slot:WorldSlot)=WorldCreation(WorldCreationStatus.CREATED,
            SlotOpening(slot,SlotState.READY,40101,null,null))
        fun header(id:UUID,v:Int)=ByteBuffer.allocate(33).putInt(0x56504331).putShort(v.toShort())
            .putShort(2).putLong(id.mostSignificantBits).putLong(id.leastSignificantBits)
            .putLong(40101).put(0).array()
        val one=WorldSlot.ONE
        val two=WorldSlot.TWO
        val three=WorldSlot.THREE
        val ivy=HeroIdentity.newHero().copy(name="Ivy")
        val rue=HeroIdentity.newHero().copy(name="Rue")
        val world=UUID.randomUUID()
        val first=directory.resolve(one.basename)
        val second=directory.resolve(two.basename)
        val third=directory.resolve(three.basename)
        val backup=directory.resolve(two.basename+".bak")
        try {
            first.writeBytes(ByteBuffer.allocate(16).putInt(0x56535052).putInt(3).putLong(1).array())
            book().choose(ivy)
            book().assign(created(one))
            book().choose(rue)
            check(book().assigned(one)==ivy)
            third.writeBytes(header(UUID.randomUUID(),1))
            book().assign(created(three))
            book().choose(ivy)
            check(book().reserve(two,ivy,world))
            check(!book().reserve(three,ivy,UUID.randomUUID()))
            check(book().assigned(one)==null)
            book().releaseVacant(two)
            check(book().assigned(one)==ivy)
            check(book().reserve(two,ivy,world))
            second.writeBytes(header(world,3))
            backup.writeBytes(second.readBytes())
            // Process recreation before assignment can recover the claim.
            check(book().assigned(two)==ivy)
            book().assign(created(two))
            val live=HeroOath(ivy.id,world,1)
            check(book().record(two,live))
            check(!book().ordinary(two) && book().ordinary(three))
            check(!book().record(three,live))
            book().choose(rue)
            second.writeBytes(header(world,5))
            check(book().assigned(two)==ivy && book().assigned(three)==rue)
            check(!book().record(two,live.copy(hero=rue.id)))
            check(!book().record(two,live.copy(world=UUID.randomUUID())))
            check(book().record(two,live.copy(state=2)))
            book().choose(ivy)
            check(book().chosen==rue && book().list().toSet()==setOf(ivy,rue))
            check(book().assigned(one)==null && book().assigned(two)==null && book().assigned(three)==rue)
            second.writeBytes(backup.readBytes())
            check(!book().record(two,live) && book().assigned(two)==null)
            check(book().record(two,live.copy(state=3)))
            check(book().retired(ivy.id) && !book().retired(rue.id))
            println("Verified roster switch, failed creation cleanup, backup identity, stale oath rejection and retirement")
        }finally{
            listOf(first,second,third,backup).forEach{it.delete()}
            directory.delete()
        }
    }
}
