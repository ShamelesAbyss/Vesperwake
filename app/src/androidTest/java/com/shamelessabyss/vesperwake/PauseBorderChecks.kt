// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object PauseBorderChecks {
    fun verify() {
        check(PauseBorder.sealSize(1f,Float.NaN,48)==0)
        check(PauseBorder.sealSize(Float.POSITIVE_INFINITY,100f,48)==0)
        for(d in listOf(.75f,1f,1.35f,1.5f,2.625f,3f,4f)) {
            val h=(48*d).toInt()
            for(room in 0..960) {
                val size=PauseBorder.sealSize(d,room.toFloat(),h)
                if(room<38*d)check(size==0)
                if(size>0)check(size+20*d<=room+.01f && size<=h-12*d+.01f && size>=18*d)
                val w=PauseBorder.sceneWidth(d,room,(34*d).toInt())
                if(w>0)check(w<=room-(30*d).toInt() && w>=100*d && w<=160*d)
            }
            check(PauseBorder.sealSize(d,60*d,h)>0)
            check(PauseBorder.sceneWidth(d,(200*d).toInt(),(36*d).toInt())>0)
        }
        fun print(region:Int,home:Homestead?=null,room:Understory?=null):IntArray {
            val row=IntArray(28).apply { this[10]=region; this[27]=0x54524c31 }
            val field=WaterRoad(row,77,house=home,understory=room)
            val pixels=PauseBorder.pixels(field)
            check(pixels.size==160*32 && pixels.all { it==0 || it ushr 24==255 })
            check(pixels.contentEquals(PauseBorder.pixels(field)))
            check(row[10]==region && row.count { it!=0 }==2)
            return pixels
        }
        val ink=(1..23).map { print(it).contentHashCode() }
        check(ink.toSet().size>=7)
        fun cabin(stage:Int,roost:Int)=Homestead(42,6,3,2,IntArray(13),IntArray(13),4,stage,roost)
        val roof=print(2,cabin(0,1))
        check(!roof.contentEquals(print(2,cabin(0,0))))
        check(!roof.contentEquals(print(2,cabin(0,2))))
        check(!roof.contentEquals(print(2,cabin(2,1))))
        check(!roof.contentEquals(print(2)))
        check(print(11,cabin(0,1)).contentEquals(print(11)))
        val page=IntArray(28)
        intArrayOf(0x554e4431,42,17,-1,3,3,36,1,0x44495031,3,3).copyInto(page,15)
        val table=print(23,room=checkNotNull(Understory.read(page)))
        page.fill(0,23)
        check(!table.contentEquals(print(23,room=checkNotNull(Understory.read(page)))))
        println("PAUSE_BORDER_PASS 23 regions, roost, bite, workshops, 7 densities")
    }
}
