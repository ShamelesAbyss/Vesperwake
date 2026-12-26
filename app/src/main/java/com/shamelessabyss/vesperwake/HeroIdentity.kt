// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.io.DataInputStream
import java.util.UUID

/** Cosmetic profile. A new Continental oath may bind only its stable UUID.
 * Equipment, pack contents and progression always stay with the world. */
internal data class HeroIdentity(val id: UUID, val name: String, val look: List<Int>) {
    companion object {
        val labels = listOf("Build", "Face", "Skin", "Hair", "Hair dye", "Outerwear", "Cloth", "Lantern")
        val choices = listOf(
            listOf("Scout", "Broad", "Trail cape"),
            listOf("Freckles", "Glass lens", "Wind stripe"),
            listOf("Umber", "Bronze", "Honey", "Rose", "Pearl"),
            listOf("Crop", "Braid", "Topknot", "Waves"),
            listOf("Midnight", "Auburn", "Flax", "Silver", "Iris"),
            listOf("Split coat", "Cravat", "Sash"),
            listOf("Damson", "Verdigris", "Fireweed", "Indigo", "Ochre"),
            listOf("Honey", "Sea glass", "Star cage")
        )
        fun newHero()=HeroIdentity(UUID.randomUUID(), "", listOf(0,0,2,1,0,1,1,0))
        fun validName(name: String):Boolean = name.length in 1..32 && name.isNotBlank() &&
            name == name.trim() && name.none {
                it=='|' || it.isISOControl() || it.category==CharCategory.FORMAT ||
                    it.category==CharCategory.LINE_SEPARATOR || it.category==CharCategory.PARAGRAPH_SEPARATOR
            }
        fun decode(key:String, value:String):HeroIdentity? {
            if(key.length!=36 || value.length>42) return null
            val id=runCatching { UUID.fromString(key) }.getOrNull() ?: return null
            if(id.toString()!=key || !value.startsWith("1|")) return null
            val name=value.drop(10)
            if(!validName(name)) return null
            val look=choices.indices.map { i ->
                val n=value[i+2]-'0'
                if(n !in choices[i].indices) return null
                n
            }
            return HeroIdentity(id,name,look)
        }

        fun matchesOath(binding:String?,world:UUID):Boolean =
            binding!=null && (2..5).any { binding.startsWith("continental/$it/$world/") }

        fun worldName(binding:String?,entry:String?):String? {
            if(binding==null || entry==null || !entry.startsWith("$binding|"))return null
            return entry.substringAfter('|').takeIf(::validName)
        }

        // Exactly the immutable prefix. The VPC1 envelope version and VSPR
        // body version can advance independently without changing identity.
        // Classic has no UUID. Its assignment is local to the slot and seed.
        fun binding(input:DataInputStream):String? = when(input.readInt()){
            0x56535052 -> if(input.readInt() in 1..5) "classic/"+input.readLong() else null
            0x56504331 -> {
                val envelope=input.readUnsignedShort()
                val terrain=input.readUnsignedShort()
                val id=UUID(input.readLong(),input.readLong())
                val seed=input.readLong()
                val size=input.readUnsignedByte()
                if(envelope !in 1..5 || terrain !in 1..5 || id==UUID(0,0) || size !in 0..6) null
                else if(terrain==5 && input.read().let { it!='U'.code && it!='I'.code && it!='F'.code }) null
                else "continental/$terrain/$id/$seed/$size"
            }
            else -> null
        }
    }
    fun encode():String = "1|"+look.joinToString("")+name
}

/** A validated read on the active native session, never a UI death decision. */
internal data class HeroOath(val hero:UUID,val world:UUID,val state:Int) {
    val retired get()=state>=2
    companion object {
        const val PAGE=31
        fun read(p:IntArray):HeroOath? {
            require(p.size==28 && p[0]==0x4f415431 && p[1] in 0..3)
            if(p[1]==0) return null
            fun word(i:Int)=(p[i].toLong() shl 32) or (p[i+1].toLong() and 0xffffffffL)
            val hero=UUID(word(2),word(4))
            val world=UUID(word(6),word(8))
            require(hero!=UUID(0,0) && world!=UUID(0,0) && world!=hero)
            return HeroOath(hero,world,p[1])
        }
    }
}

/**
 * Customize each production 32×48 right-facing Surveyor frame in place.
 * Preserve the legs, pack, tool and all frame anchors. Movement and contact
 * timing come from the source rig in generate_prisma_atlas.py.
 */
internal object HeroPixels {
    private const val INK=0x211e32
    private const val BRASS=0xe0ae72
    private val hair=intArrayOf(0x363047,0xa04936,0xe8b35e,0xc4c3d3,0x8e6cba)
    private val skin=intArrayOf(0x854b3e,0xb86e48,0xe5a064,0xf2b395,0xffddbf)
    private val cloth=intArrayOf(0xa76c99,0x3a9994,0xca5954,0x586ab0,0xc48b42)
    private val lamp=intArrayOf(0xffbf62,0x58e4bf,0xb796ff)
    /** Exactly the dye mixed into the live portrait, before shading. */
    fun swatch(feature:Int,option:Int):Int? {
        val palette=when(feature) {
            2 -> skin
            4 -> hair
            6 -> cloth
            7 -> lamp
            else -> return null
        }
        return palette[option] or -0x1000000
    }
    private fun dark(c:Int)=((c and 0xfefefe) ushr 1)+0x0d0916
    private fun light(c:Int)=((c and 0xfefefe) ushr 1)+0x7f7362

    fun tailor(p:IntArray, frame:Int, hero:HeroIdentity) {
        require(p.size==32*48 && frame in 0..23)
        val a=hero.look
        val bob=when(frame){5,9,12,13,19 -> -1; 18 -> -2; 21,23 -> 1; 22 -> 3; else -> 0}
        val sway=when(frame){
            in 0..3 -> intArrayOf(0,1,0,-1)[frame]
            in 4..11 -> (frame-4)%3-1
            in 14..17 -> (frame-14)%3-1
            else -> frame%2-1
        }
        val coat=cloth[a[6]]
        val locks=hair[a[4]]
        val face=skin[a[2]]
        fun fill(l:Int,t:Int,r:Int,b:Int,c:Int) {
            for(y in t+bob..b+bob) for(x in l..r) p[y*32+x]=if(c==0) 0 else c or -0x1000000
        }
        fun strip(l:Int,t:Int,r:Int,c:Int)=fill(l,t,r,t,c)
        for(i in p.indices) {
            p[i]=when(p[i] and 0xffffff){
                0x96769b -> coat or -0x1000000
                0x574161 -> dark(coat) or -0x1000000
                0xb596b3 -> light(coat) or -0x1000000
                else -> p[i]
            }
        }
        if(a[0]==1){
            fill(10,19,24,22,INK)
            fill(11,20,23,22,coat)
            strip(11,20,23,light(coat))
            fill(23,22,24,23,dark(coat))
        } else if(a[0]==2){
            for(y in 19..34){
                val x=11-(y-19)/4
                fill(x,y,14,y,INK)
                strip(x+1,y,13,dark(coat))
                if(y in 31..32) strip(x+1,y,12,BRASS)
            }
            strip(10,19,21,light(coat))
        }
        if(a[5]==1){
            fill(12,17,22,19,dark(coat))
            strip(12,18,22,0xffce77)
            fill(13,20,15,23,0xe59457)
            strip(14,24,15,0xffde92)
        } else if(a[5]==2){
            for(i in 0..8) {
                val x=21-i
                fill(x,20+i,x+1,20+i,0xffdaa0)
                strip(x,20+i,x,0xa55449)
            }
        }
        // Open face, luminous rim and hood trim remain readable in a shaft.
        fill(11,4,25,16,INK)
        for(y in 4..6) {
            strip(11,y,13-(y-4),0)
            strip(22+(y-4),y,25,0)
        }
        fill(12,6,23,13,locks)
        fill(15,8,24,14,face)
        fill(17,15,23,16,dark(face))
        fill(16,10,17,12,dark(face))
        fill(21,10,22,11,INK)
        strip(22,10,22,0xfff6d0)
        strip(21,14,23,dark(face))
        when(a[1]){
            0 -> {strip(18,12,18,0x904c43);strip(20,13,20,0x904c43)}
            1 -> {
                fill(19,9,25,12,INK)
                strip(14,10,19,BRASS)
                fill(20,10,24,11,0x559baf)
                strip(22,10,23,0xe4fff3)
            }
            2 -> {strip(16,13,20,0x563858);strip(18,12,19,0xe3af68)}
        }
        fill(14,5,21,8,locks)
        strip(15,5,20,light(locks))
        strip(12,7,14,light(locks))
        when(a[3]){
            0 -> {strip(13,9,17,locks);strip(14,10,15,locks)}
            1 -> for(i in 0..4){
                val x=10-i/2+(i%2)
                fill(x,10+i*2,x+3,12+i*2,INK)
                strip(x+1,11+i*2,x+2,if(i==4) BRASS else locks)
            }
            2 -> {
                fill(10,3,16,7,INK);fill(11,4,15,6,locks)
                strip(12,4,14,light(locks));strip(13,7,16,BRASS)
            }
            3 -> {
                fill(9,8,14,16,INK);fill(10,8,13,15,locks)
                strip(9,10,11,light(locks));strip(12,14,14,light(locks))
                fill(16,7,18,10,locks)
            }
        }
        val lx=3+sway
        val fire=lamp[a[7]]
        fill(lx+1,30,lx+4,35,fire)
        fill(lx+2,31,lx+3,34,0xfffbdc)
        if(a[7]==1){
            strip(lx+1,30,lx+4,INK)
            strip(lx+1,35,lx+4,INK)
            strip(lx+2,37,lx+3,fire)
        }else if(a[7]==2){
            strip(lx,30,lx+5,BRASS)
            strip(lx,33,lx+5,BRASS)
            fill(lx+3,30,lx+3,35,dark(fire))
        }
    }
}
