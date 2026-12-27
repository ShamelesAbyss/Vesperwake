// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** A frame-level host regression. Generate the same Kotlin submission as a
 * Vulkan field frame. Only the immutable VRG1 and C4 inputs are fixtures. */
private class HistoryFixture(val region:Int,rank:Int=8) {
    val tiles=IntArray(64*32){if(it/64>=16)1 else 0}
    val geology=ByteArray(64*64){if(it in 1024..2047)25 else 0}
    val grove=IntArray(64*7)
    val water=IntArray(28)
    val trail=IntArray(28).apply { this[27]=0x54524c31 }
    var marks:List<HorizonMark> = emptyList()
    val root=16*64+20
    fun verge(x:Int,tag:Int) {
        val i=(x+32)*7
        grove[i]=x
        grove[i+3]=region
        grove[i+4]=tag
        grove[i+6]=0x56524731
    }
    init { verge(-12,rank) }
    fun draw(cx:Double=0.0,cy:Double=0.0,tick:Long=0L,day:Float=.8f,
             rain:Boolean=false,vista:Int=800,limit:Int=2048,art:Boolean=true):LumenQuadBatch {
        val road=WaterRoad(trail,2L,scenery=RootsPanel(0,IntArray(28),grove,IntArray(0),water))
        val b=LumenQuadBatch(limit)
        b.artReady=art
        RegionalHistory.draw(b,road,512f,256f,cx,cy,16f,-32,-16,64,32,tiles,geology,
            0L,day,rain,tick,vista,marks)
        check(b.dropped==0 && b.count<=RegionalHistory.LIMIT)
        for(i in 0 until b.count){
            val at=i*16
            check(b.floats[at+2]>b.floats[at] && b.floats[at+3]>b.floats[at+1])
            check(b.floats[at+11] in .1f.. .95f)
        }
        return b
    }
}

fun main() {
    val bodies=mutableSetOf<Int>()
    var peak=0
    var mobile=0
    for(region in 1..8){
        val scene=HistoryFixture(region)
        val b=scene.draw()
        check(b.count in 12..32)
        val still=scene.draw()
        check(b.floats.contentEquals(still.floats))
        check(!b.floats.contentEquals(scene.draw(rain=true).floats))
        check(!b.floats.contentEquals(scene.draw(day=.01f).floats))
        val moved=scene.draw(cx=-.25,cy=.5)
        check(b.count==moved.count)
        for(i in 0 until b.count*16){
            val dx=when(i%16){0,2->4f;1,3->-8f;else->0f}
            check(abs((b.floats[i]+dx)-moved.floats[i])<.001f)
        }
        check(b.floats.contentEquals(scene.draw().floats))
        val forms=mutableSetOf<Int>()
        var motion=false
        for(rank in 0..31){
            val f=HistoryFixture(region,rank)
            val frame=f.draw(vista=8192)
            val n=frame.count
            val hash=(0 until n).fold(1){v,i->
                (0..3).fold(v){h,c->h*31+frame.floats[16*i+c].toInt()}
            }
            forms.add(hash)
            if(rank==0)bodies.add(hash)
            peak=maxOf(peak,n)
            val windy=f.draw(vista=8192,tick=123)
            if(!windy.floats.contentEquals(frame.floats))motion=true
            check(n in 12..32 && windy.count in 12..32)
        }
        check(forms.size>=4)
        if(motion)mobile++
    }
    check(bodies.size==8 && mobile>=5)
    val q=HistoryFixture(2)
    check(q.draw(limit=799).count==0 && q.draw(art=false).count==0)
    q.marks=listOf(HorizonMark(0,-12,0,0,false,false,0))
    check(q.draw().count==0)
    q.marks=emptyList()
    q.trail[2]=1
    q.trail[3]=-10
    check(q.draw().count==0)
    q.trail[2]=0
    q.water[9]=1
    q.water[15]=-12
    check(q.draw().count==0)
    q.water[9]=0
    q.tiles[q.root-64]=1
    check(q.draw().count==0)
    q.tiles[q.root-64]=0
    q.geology[q.root]=1
    check(q.draw().count==0)
    q.geology[q.root]=25
    q.grove[20*7+5]=111
    check(q.draw().count==0)
    q.grove[20*7+5]=0
    for(i in listOf(19,21))q.grove[i*7+2]=2
    check(q.draw().count==0)
    for(i in listOf(19,21))q.grove[i*7+2]=0
    for(i in listOf(-2,2))q.tiles[q.root+i]=0
    val stepped=q.draw()
    check((0 until stepped.count).any{stepped.floats[it*16+3]==272f})
    for(i in listOf(-2,2))q.tiles[q.root+64+i]=0
    check(q.draw().count==0)
    val same=HistoryFixture(2)
    same.verge(-7,25)
    check(same.draw().floats.contentEquals(HistoryFixture(2).draw().floats))
    same.verge(11,39)
    check(same.draw().count>HistoryFixture(2).draw().count)
    val limited=same.draw(limit=800)
    val original=HistoryFixture(2).draw()
    check(limited.count==original.count &&
        limited.floats.copyOf(limited.count*16).contentEquals(original.floats.copyOf(original.count*16)))
    same.trail[27]=0
    check(same.draw().count==0)
    println("VRG1 climates=${bodies.size} moving=$mobile maxQuads=$peak")
}
