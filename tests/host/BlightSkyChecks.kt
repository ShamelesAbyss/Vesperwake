// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.Biome

/** Replay actual WLD1 and TRL1 field shapes through SkyTransit. */
fun main() {
    val trail=IntArray(28).apply {this[10]=3;this[16]=20;this[27]=0x54524c31}
    val w=IntArray(28).apply {
        this[0]=0x574c4431;this[19]=0x42570405;this[24]=1
    }
    val b=LumenQuadBatch(2048)
    val tiles=IntArray(64*48)
    val sky=SkyTransit()
    var session=901L
    var tick=224L
    var animate=true
    fun word(region:Int=3,tier:Int=4096,ready:Boolean=true,stamp:Boolean=true,
             x:Double=87.0,world:Long=541L,missing:Boolean=false):Int {
        b.clear()
        b.artReady=ready
        trail[10]=region
        trail[25]=region-20
        trail[26]=region-20
        val road=WaterRoad(trail,session,if(missing)null else w)
        if(stamp)b.rect(0f,0f,0f,tier.toFloat(),0,12)
        sky.draw(b,1040,850,20f,x,if(region in 21..23)26.0 else 20.0,55,-4,64,tiles,road,world,20,
            Biome.VITRIAL_STEPPE,true,.68f,tick++,0.0,animate,false)
        val stops=(0 until b.count).filter { b.flags[it]==11 }
        check(stops.size<=2 && b.dropped==0)
        if(stops.isEmpty())return -1
        val i=stops.last()*16
        check(b.floats[i+15]==1f && b.floats[i+13] in 0f..1f)
        return b.floats[i+14].toInt()
    }
    check(word()==0x425730)
    repeat(5){word()}
    check(word()==0x4257f0)
    check(word(tier=800)==1)
    check(word(tier=8193)==1)
    check(word(stamp=false)==1)
    check(word(ready=false)==1)
    animate=false
    w[24]=2
    check(word()==0x4257f1)
    // Tiny 541. The two lamp directions lead to different local sides.
    w[24]=3;w[15]=3;w[19]=0x42578401
    check(word()==0x4257f7)
    w[19]=0x42574403
    check(word()==0x4257f6)
    w[19]=0x42572401;w[23]=6;w[22]=1;w[15]=7
    check(word()==0x4257fe)
    w[25]=61
    check(word()==0x4257f4)
    w[25]=0;w[19]=0x42578405;w[15]=0
    check(word()==0x4257f1)
    w[14]=1
    check(word()==1)
    w[14]=0;w[26]=90
    check(word()==1)
    w[26]=0;w[19]=0
    check(word()==1)
    w[19]=0x42570405;w[24]=0
    check(word()==1)
    w[24]=3;w[15]=3
    for(id in 1..15) {
        ++session
        check(word(id)==0x4257f2)
    }
    ++session
    check(word(1,800)==-1)
    ++session
    check(word(19)==1)
    ++session
    check(word(22)==-1)
    // Crossing a confirmed seam changes the immediate Rust identity but
    // the new tower must not replace the old one at full brightness.
    animate=true
    ++session
    w[19]=0x42570405; w[15]=0
    check(word()==0x425730)
    repeat(4) { word() }
    check(word()==0x4257f0)
    w[19]=0x42578405
    check(word()==0x425731)
    repeat(4) { word() }
    check(word()==0x4257f1)
    w[15]=3
    check(word()==0x425733)
    repeat(4) { word() }
    check(word()==0x4257f3)
    w[19]=0x42570405
    check(word()==0x4257f2)
    w[19]=0x42570401
    check(word()==0x4257f6)
    ++session
    check(word()==0x425736)
    w[19]=0
    check(word()==1)
    w[19]=0x42570401
    check(word()==0x425736)
    repeat(5) { word() }
    check(word(x=87.125)==0x4257f6)
    check(word(x=123.0)==0x425736)
    repeat(5) { word(x=123.0) }
    check(word(x=123.0,world=542L)==0x425736)
    check(word(x=123.0,world=542L,missing=true)==1)
    check(word(x=123.0,world=542L)==0x425736)
    println("BW_SKY_PASS local and contested, sheltered and restored, dormant and low")
}
