// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** WLD1 and TRL1 HUD projections. The earned route is tested in Rust. */
fun main() {
    val river=IntArray(28).apply{this[9]=1;this[15]=-12;this[16]=8}
    fun panel(page:Int)=RootsPanel(page,IntArray(28).apply{this[7]=100},IntArray(0),IntArray(0),river)
    val roots=panel(0)
    val a=IntArray(28).apply { this[27]=0x54524c31; this[10]=15 }
    val p=IntArray(28).apply {
        this[0]=0x574c4431
        this[8]=84; this[9]=92; this[11]=5; this[12]=383; this[13]=1
        this[21]=319; this[22]=3; this[23]=7; this[24]=1; this[25]=60; this[26]=85
    }
    fun road()=WaterRoad(a,1,p,roots)
    var batch=LumenQuadBatch(128)
    fun capture(tick:Long):Int {
        batch.clear()
        road().manifestation(batch,390f,230f,317.5,298.28,28f,317.5,298.28,tick)
        check(batch.dropped==0)
        for(i in 0 until batch.count){
            val j=i*16
            check(batch.floats[j+2]>batch.floats[j] && batch.floats[j+3]>batch.floats[j+1])
        }
        return batch.count
    }
    p[13]=0; p[8]=80
    check("Lift out" in road().status().orEmpty())
    val unmarked=capture(0)
    for(dx in listOf(-1,1)){
        p[13]=dx
        val bearing=if(dx<0)"W 1" else "E 1"
        p[8]=84
        check(road().fieldNotice && !road().quietTrail && road().prompt()=="Oracle passage")
        check(road().command(3)=="Cut "+bearing)
        check(road().command(4)=="Tongue lift")
        check(road().command(5)=="Call Walking Furnace")
        check("Cut "+bearing in road().status().orEmpty())
        for(t in 0L..239L) {
            check(capture(t)==unmarked+5)
            val tip=(unmarked+2)*16
            check((batch.floats[tip]-390f)*dx>0)
            check((batch.floats[tip]-batch.floats[unmarked*16])*dx>0)
        }
        batch=LumenQuadBatch(unmarked+4)
        check(capture(0)==unmarked)
        batch=LumenQuadBatch(128)
        p[8]=80
        val walk=road().status().orEmpty()
        check("Walk "+bearing in walk && "1 stone + 2 Lumen" in walk)
        p[5]=9; p[1]=4
        check("Dodge" in road().status().orEmpty())
        p[5]=0; p[1]=0
        p[14]=1; p[19]=3
        check("Quake" in road().status().orEmpty())
        p[14]=0; p[19]=0; p[26]=90
        check(road().prompt()!="Oracle passage")
        p[26]=85; p[25]=95
        check(road().prompt()!="Oracle passage")
        p[25]=60
    }
    p[25]=0; p[13]=0; p[11]=10; p[26]=0
    check(road().prompt()=="Oracle of Ash")
    check("Bring   /   1 stone + 2 Lumen"==road().status())
    p[11]=5; p[12]=895; p[26]=85
    check("Rematch" in road().status().orEmpty())
    p[11]=0; p[26]=0
    check(!road().fieldNotice)
    p[12]=367; p[23]=6
    check(road().fieldNotice && "Furnace" in road().status().orEmpty())
    p[8]=95
    check("Center" in road().status().orEmpty())
    p[26]=84
    check(road().command(5)=="Cut alcove" && !road().fieldNotice)
    p[26]=0; p[21]=0; p[8]=0; p[9]=0
    a[2]=1; a[20]=0x534b02; a[13]=1
    val line=road().status()!!
    check(road().displaysSkyGuide(line) && !road().displaysSkyGuide(line+" "))
    check(!WaterRoad(a,1,p,panel(1)).displaysSkyGuide(line))
    check(!WaterRoad(a,1).displaysSkyGuide(line))
    a[2]=0
    check(!road().displaysSkyGuide(line))
    println("Oracle approach, both cuts, cost, HUD priority, sky deduplication and 480 chevrons passed")
}
