// SPDX-License-Identifier: Apache-2.0
// Standalone JVM check. Compile alongside HeroIdentity.kt, run from repo root.
package com.shamelessabyss.vesperwake

import java.io.DataInputStream
import java.io.File
import java.nio.ByteBuffer
import javax.imageio.ImageIO

fun main() {
    val h=HeroIdentity.newHero().copy(name="Juniper")
    val key=h.id.toString()
    check(HeroIdentity.decode(key,h.encode())==h)
    check(HeroIdentity.decode(key,"1|99999999Juniper")==null)
    check(HeroIdentity.decode(key,"1|00000000June|extra")==null)
    check(HeroIdentity.decode(key,"1|00000000   ")==null)
    check(HeroIdentity.decode(key,"2|00000000June")==null)
    check(HeroIdentity.decode("oops",h.encode())==null)
    check(HeroIdentity.newHero().id!=h.id)
    fun prefix(bytes:ByteArray)=DataInputStream(bytes.inputStream()).use { HeroIdentity.binding(it) }
    fun world(version:Int,id:Long,terrain:Int=2,marker:Int=if(terrain==5)'U'.code else 0)=prefix(ByteBuffer.allocate(34).putInt(0x56504331)
        .putShort(version.toShort()).putShort(terrain.toShort()).putLong(0).putLong(id).putLong(40101).put(0).put(marker.toByte()).array())
    for(terrain in 2..5) {
        val tag=checkNotNull(world(1,1,terrain))
        check(HeroIdentity.matchesOath(tag,java.util.UUID(0,1)))
        check(!HeroIdentity.matchesOath(tag,java.util.UUID(0,2)))
        check(HeroIdentity.worldName(tag,"$tag|Juniper Hill")=="Juniper Hill")
        check(HeroIdentity.worldName(world(1,2,terrain),"$tag|Juniper Hill")==null)
        check(HeroIdentity.worldName(tag,"$tag|A|B")==null)
    }
    check(!HeroIdentity.matchesOath(world(1,1,1),java.util.UUID(0,1)))
    check(world(1,1,6)==null)
    check(world(1,1,5,'C'.code)==null)
    check(world(5,1,5)!=null)
    check(world(1,1)!=null && world(1,1)==world(4,1))
    check(world(1,1)==world(5,1))
    check(HeroIdentity.decode(key,"1|00210110Juniper")==h)
    val p=IntArray(28)
    p[0]=0x4f415431
    check(HeroOath.read(p)==null)
    p[1]=1
    check(runCatching{HeroOath.read(p)}.isFailure)
    p[2]=-1;p[3]=-1;p[4]=0;p[5]=5;p[7]=15;p[9]=4
    val oath=HeroOath.read(p)!!
    check(oath.hero==java.util.UUID(-1,5) && oath.world==java.util.UUID(15,4) && !oath.retired)
    for (state in 2..3) {p[1]=state;check(HeroOath.read(p)!!.retired)}
    p[1]=4
    check(runCatching{HeroOath.read(p)}.isFailure)
    check(world(3,1)!=world(3,2) && world(4,0)==null && world(8,1)==null)
    fun classic(version:Int)=prefix(ByteBuffer.allocate(16).putInt(0x56535052)
        .putInt(version).putLong(-8).array())
    check(classic(3)=="classic/-8" && classic(3)==classic(5))
    check(classic(6)==classic(5) && classic(7)==null)
    val restored=File("core/src/test/resources/vein_classic_v6.hex").readLines()
        .joinToString("").chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    check(prefix(restored)=="classic/142")
    val image=ImageIO.read(File("app/src/main/assets/prisma/surveyor_atlas.png"))
    var tested=0
    for(frame in 0..23) {
        val source=image.getRGB((frame%9)*36+2,(frame/9)*52+2,32,48,null,0,32)
        for((i,choices) in HeroIdentity.choices.withIndex()) {
            val variants=mutableSetOf<Int>()
            for(n in choices.indices){
                val choice=h.copy(look=h.look.mapIndexed { k,j->if(k==i)n else j })
                val pixels=source.copyOf()
                HeroPixels.tailor(pixels,frame,choice)
                check(!pixels.contentEquals(source))
                val dye=HeroPixels.swatch(i,n)
                if(i==2 || i==4 || i==6 || i==7) {
                    check(dye!=null && dye in pixels) { "Picker color missing from frame $frame, feature $i, choice $n" }
                } else check(dye==null)
                check(pixels.sliceArray(41*32 until 48*32).contentEquals(source.sliceArray(41*32 until 48*32)))
                variants.add(pixels.contentHashCode())
                tested++
            }
            check(variants.size==choices.size){"Unseen variant at frame $frame choice $i"}
        }
    }
    println("Verified $tested style/frame variants, Hero roundtrip and slot identity")
}
