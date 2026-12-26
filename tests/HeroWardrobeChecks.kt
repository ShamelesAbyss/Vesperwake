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
private fun store(data:MutableMap<String,String>,commit:()->Boolean={true}):SharedPreferences {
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
                        "commit","apply" -> {data.clear();data.putAll(pending);commit()}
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
            val extra=WorldSlot.numbered(721)
            val save=directory.resolve(extra.basename)
            val stage=directory.resolve(extra.basename+".new")
            val good=directory.resolve(extra.basename+".verified")
            val prior=entries.toMap()
            try {
                val dir=SlotDirectory(directory.toPath())
                val made=dir.createWithReceipt(extra,"-9223372036854775808")
                check(made.status==WorldCreationStatus.CREATED)
                val wanderer=HeroIdentity.newHero().copy(name="Hale")
                book().choose(wanderer)
                book().choose(rue)
                check(book().eligible(wanderer) && !book().eligible(ivy))
                check(!book().eligible(wanderer.copy(name="Stale")))
                check(!book().reserve(extra,ivy,UUID.randomUUID(),ExpeditionHero(ivy)))
                check(!book().reserve(extra,wanderer,UUID.randomUUID(),ExpeditionHero(null)))
                book().assign(made,"Flint",ExpeditionHero(wanderer))
                check(book().assigned(extra)==wanderer && book().chosen==rue)
                book().assign(made,"Flint",ExpeditionHero(null))
                check(book().assigned(extra)==null && book().chosen==rue)
                val pending=WorldSlot.numbered(722)
                check(book().reserve(pending,wanderer,UUID.randomUUID(),ExpeditionHero(wanderer)))
                check(!book().eligible(wanderer) && book().chosen==rue)
                book().releaseVacant(pending)
                check(book().eligible(wanderer))
                book().assign(made,"Flint")
                val bytes=save.readBytes()
                good.writeBytes(bytes)
                val row=book().listing(extra)
                check(row.matches("fLiNT") && row.matches("721") && row.matches(Long.MIN_VALUE.toString()))
                check(!book().revise(row,extra,deleted=true))
                check(!book().revise(row,one,name="Bad|name"))
                val noSpace=HeroWardrobe(directory,store(entries){ false })
                check(!noSpace.revise(row,one,name="Not saved") && book().listing(extra)==row)
                check(book().revise(row,one,name="Reed Basin"))
                check(!book().revise(row,one,deleted=true))
                val renamed=book().listing(extra)
                check(renamed.matches("reed basin") && book().assigned(extra)==rue)
                stage.writeBytes(bytes)
                check(!book().revise(renamed,one,deleted=true))
                check(stage.delete())
                check(book().revise(renamed,one,deleted=true))
                check(!book().revise(renamed,one,name="Stale") && extra !in dir.vacantSlots())
                val hidden=book().listing(extra)
                check(hidden.deleted && book().assigned(extra)==rue)
                check(bytes.contentEquals(save.readBytes()) && bytes.contentEquals(good.readBytes()))
                stage.writeBytes(bytes)
                check(book().revise(hidden,one,deleted=false))
                check(dir.open(extra).state==SlotState.READ_ONLY && stage.delete())
                check(book().listing(extra)==renamed && book().assigned(extra)==rue)
                check(book().revise(renamed,one,deleted=true))
                save.writeBytes(Sandbox.begin(100).encode())
                check(!book().listing(extra).deleted && book().listing(extra).name==null)
                check(!book().revise(hidden,one,deleted=false))
                check(prior.all { (k,v) -> entries[k]==v })
                // The same Deep Country bytes the Rust/Kotlin contract tests open.
                val profile=java.io.File("core/src/test/resources/deep_country_leat.hex")
                    .readLines().joinToString("").chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                val continent=WorldSlot.numbered(808)
                val file=directory.resolve(continent.basename)
                try {
                    val issued=dir.createContinentalWithReceipt(continent,profile)
                    check(issued.status==WorldCreationStatus.CREATED)
                    book().assign(issued,"Wildbank",ExpeditionHero(wanderer))
                    val named=book().listing(continent)
                    check(named.matches("40101") && named.matches("wildbank"))
                    val archiveId=checkNotNull(book().archiveId(named))
                    for((key,value) in listOf(
                        "pending."+continent.name to "unconfirmed",
                        "oathHero.$archiveId" to wanderer.id.toString(),
                        "oath."+wanderer.id to archiveId.toString(),
                        "retired."+wanderer.id to archiveId.toString())) {
                        check(entries.put(key,value)==null)
                        check(book().archiveId(named)==null)
                        entries.remove(key)
                    }
                    check(book().archiveId(named)==archiveId)
                    check(book().revise(named,one,deleted=true))
                    check(book().archiveId(named)==null && book().archiveId(book().listing(continent))==null)
                    check(book().listing(continent).deleted && book().assigned(continent)==wanderer)
                    check(book().revise(book().listing(continent),one,deleted=false))
                    check(book().listing(continent)==named && profile.contentEquals(file.readBytes()))
                    check(book().retired(ivy.id) && book().chosen==rue)
                } finally { file.delete() }
            } finally {
                listOf(save,stage,good).forEach { it.delete() }
            }
            println("Verified expanded slot search, rename, stale/failing writes, interrupted restore and Hero preservation")
            println("Verified roster switch, failed creation cleanup, backup identity, stale oath rejection and retirement")
        }finally{
            listOf(first,second,third,backup).forEach{it.delete()}
            directory.delete()
        }
    }
}
