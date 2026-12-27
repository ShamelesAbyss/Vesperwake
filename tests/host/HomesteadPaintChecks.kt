// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs
import kotlin.math.max

/** Kotlin/JVM host check against the same LumenQuadBatch as field rendering. */
private fun home(boards:Int=4,region:Int=3,roof:IntArray=intArrayOf(0,0,2,3,4,5,6,5,4,3,0,0,0),
                 lamps:IntArray=intArrayOf(0,4,0,0,2,0,0,0,3,0,5,0,0)) =
    Homestead(-71,-18,boards,region,roof,lamps)

private fun picture(h:Homestead?,distance:Double=42.0,player:Double=distance,budget:Int=4096,
                    tick:Long=0L,day:Float=.74f,rain:Boolean=false,width:Int=1040,
                    height:Int=850,u:Float=24f,room:Int=2048,ready:Boolean=true,marks:Int=0):LumenQuadBatch {
    val b=LumenQuadBatch(room)
    b.artReady=ready
    HomesteadPaint.draw(b,h,width*.5f,height*.5f,-70.5-distance,-18.0,u,
        tick,day,rain,budget,-70.5-player,marks)
    check(b.dropped==0 && b.criticalDrops==0 && b.count==b.attempted)
    check(b.count<=when {budget<1600->72;budget<2048->112;else->144})
    for(i in 0 until b.count){
        val p=i*16
        val f=b.floats
        check(f[p]>=0f && f[p+1]>=0f && f[p+2]<=width && f[p+3]<=height)
        check(f[p]<f[p+2] && f[p+1]<f[p+3] && b.flags[i]==0)
        check(f[p+11] in 0f..1f && f[p+15] in 0f..1f)
    }
    return b
}

private fun same(a:LumenQuadBatch,b:LumenQuadBatch):Boolean =
    a.count==b.count && a.floats.copyOf(a.count*16).contentEquals(b.floats.copyOf(b.count*16))

private fun survey() {
    val h=home()
    val b=picture(h,budget=800)
    val f=b.floats
    // The crossbar spans exactly one surveyed cell on the home axis.
    val marker=16*(b.count-2)
    val tile=f[marker+2]-f[marker]
    val mid=f[marker]+tile*.5f
    val base=f[1]
    check(tile>1 && mid>520)
    fun equal(a:Float,b:Float)=abs(a-b)<.002f
    for(i in 2..9) {
        val top=16*(4+2*(i-2))
        check(equal(f[top],mid+(i-6.5f)*tile))
        check(equal(f[top+2],mid+(i-5.5f)*tile))
        check(equal(f[top+1],base-h.roof[i]*tile))
    }
    // Locate all paid lights independently of trim and timber. Includes
    // two lamps outside the walls and two embedded in the facade.
    val light=(0 until b.count).filter { f[16*it+8]==1f && f[16*it+9]==241/255f }
    check(light.size==4)
    for((index,i) in listOf(1,4,8,10).withIndex()) {
        val p=light[index]*16
        check(equal((f[p]+f[p+2])*.5f,mid+(i-6)*tile))
        check(equal((f[p+1]+f[p+3])*.5f,base-(h.lamps[i]-.5f)*tile))
    }
    val ignored=home()
    ignored.roof[0]=12
    ignored.lamps[11]=9
    ignored.lamps[0]=4
    check(same(picture(h),picture(ignored)))
    val tower=home()
    tower.roof[8]=10
    check(!same(picture(h),picture(tower)))
    val unlit=home(lamps=IntArray(13))
    check(!same(picture(h),picture(unlit)))
    check(same(picture(unlit),picture(unlit,tick=47)))
    check(!same(picture(h),picture(h,tick=47)))
    check(same(picture(h),picture(h)))
    check(!same(picture(h),picture(h,rain=true)))
    check(!same(picture(h),picture(h,day=.11f)))
    for(i in 1..6)check(picture(home(boards=i)).count==picture(home(boards=0)).count+i+1)
    check((1..8).map {picture(home(region=it)).floats.contentHashCode()}.toSet().size==8)
}

private fun roofTrim() {
    // Compare shape alone. The marker, stocked boards and every lit
    // bay keep the same positions even when the roof materials differ.
    val roof=intArrayOf(0,0,0,3,6,4,5,4,6,3,0,0,0)
    fun profile(region:Int,lamps:IntArray=IntArray(13))=home(6,region,roof,lamps)
    fun shape(b:LumenQuadBatch)=(0 until b.count).map { p ->
        List(4){ b.floats[16*p+it] }
    }
    val lit=IntArray(13){if(roof[it]>0)3 else 0}
    fun forms(budget:Int,d:Double=42.0,lights:IntArray=IntArray(13))=(1..8).map{
        shape(picture(profile(it,lights),budget=budget,distance=d,room=528))
    }.distinct().size
    check(forms(800)==1 && forms(1600)==1)
    check(forms(2048)==4 && forms(8192,82.0)==1 && forms(8192,lights=lit)==1)
    for(region in 1..8){
        val full=picture(profile(region),tick=47,rain=true,room=528)
        val paid=picture(profile(region,lit),tick=47,rain=true,room=528)
        check((0 until full.count).none { full.floats[16*it+8]==1f && full.floats[16*it+9]==241/255f })
        check((0 until paid.count).count { paid.floats[16*it+8]==1f && paid.floats[16*it+9]==241/255f }==7)
        val blocked=picture(profile(region),room=527)
        check(same(blocked,picture(profile(region),budget=1600)))
    }
}

private fun limits() {
    val h=home()
    for(f in listOf(null,home(boards=7),home(region=0),home(roof=IntArray(12)),home(lamps=IntArray(14)),
            home(roof=IntArray(13){if(it==5)2 else 4}),home(lamps=IntArray(13){13})))
        check(picture(f).count==0)
    for(d in listOf(0.0,-3.0,21.0,26.0,128.0,-129.0,Double.NaN))check(picture(h,d).count==0)
    check(picture(h,player=128.0).count==0 && picture(h,player=22.0).count==0)
    check(picture(h,player=-42.0).count==0)
    check(picture(h,ready=false).count==0)
    check(picture(h,room=455).count==0)
    check(same(picture(h,room=456),picture(h,budget=800)))
    check(same(picture(h,room=496),picture(h,budget=1600)))
    // Trim joinery before costing a single pennant or the live canopy.
    for(n in 1..9) for(tier in intArrayOf(800,1600,2048,4096,8192)) {
        val reserve=minOf(396,n*when { tier<1600->44;tier<2048->66;else->96 })
        check(picture(h,budget=tier,room=455+reserve,marks=n).count==0)
        check(same(picture(h,budget=tier,room=456+reserve,marks=n),picture(h,budget=800)))
    }
    val near=picture(h,28.0)
    val far=picture(h,126.0)
    val full=picture(h,46.0)
    check(near.count>0 && far.count>0 && near.floats[11]<full.floats[11] && far.floats[11]<full.floats[11])
}

fun main() {
    survey()
    roofTrim()
    limits()
    val saw=home(6,4,IntArray(13){if(it%2==0)11 else 3},IntArray(13){12})
    val shutters=home(6,4,IntArray(13){11},IntArray(13))
    check(picture(shutters,tick=47,rain=true,room=528).count==143)
    check(picture(shutters,rain=true).count==141)
    val peaks=IntArray(5)
    var frames=0
    for((tier,cap) in listOf(800,1600,2048,4096,8192).withIndex()){
        for((w,h,u) in listOf(Triple(541,1199,33f),Triple(1482,1340,35f),Triple(2304,890,42f),Triple(916,412,26f))) {
            for(sign in intArrayOf(-1,1)){
                var last=0f
                for(k in 1..128) {
                    val d=k.toDouble()*sign
                    val image=picture(saw,d,d,cap,47,.38f,true,w,h,u,528)
                    frames++
                    if(image.count==0)continue
                    peaks[tier]=max(peaks[tier],image.count)
                    val x=(image.floats[0]+image.floats[2])*.5f
                    check((x-w*.5f)*sign>=last)
                    last=(x-w*.5f)*sign
                }
            }
        }
    }
    println("HOMESTEAD_PASS $frames frames, peak quads ${peaks.joinToString()}")
}
