package com.shamelessabyss.vesperwake.core

import java.util.Random
import kotlin.math.floor

fun checkRasterIndex() {
    fun validate(cells:IntArray,w:Int,h:Int) {
        val index=RasterIndex.build(cells,w,h)
        val air=Tile.AIR.ordinal
        val lums=cells.indices.filter { cells[it]==Tile.LUMEN.ordinal }
        check(lums.size==index.oreCount)
        for(i in lums.indices) check(lums[i]==index.oreIndex(i))
        for(x in 0 until w) {
            var open=true
            for(y in 0 until h) {
                val i=y*w+x
                if(cells[i]!=air) open=false
                check(open==index.rainReaches(x,y))
                // A clip does not create a surface. Only the observed neighbor authorizes a cap.
                val observedAbove=if(y==0) null else cells[(y-1)*w+x]
                check(index.exposedTop(cells,i)==(observedAbove==air))
            }
        }
        check(!index.rainReaches(-1,0) && !index.rainReaches(w,0) && !index.rainReaches(0,-1) && !index.rainReaches(0,h))
    }
    validate(intArrayOf(0),1,1)
    validate(intArrayOf(0,3,0,4,3,0,0,0,4),3,3)
    val rng=Random(1741L)
    repeat(112) {
        val g=Sandbox.begin(it.toLong()-56);val w=20+it%33;val h=18+it%43
        val col=floor(g.x).toInt()-w/2; val row=floor(g.y).toInt()-h/2
        validate(IntArray(w*h){ i->g.tile(col+i%w,row+i/w).ordinal },w,h)
        validate(IntArray(w*h){ if(rng.nextInt(10)<5) 0 else rng.nextInt(Tile.entries.size) },w,h)
    }
    check(runCatching{RasterIndex.build(IntArray(1),1,2)}.exceptionOrNull() is IllegalArgumentException)
    check(runCatching{RasterIndex.build(IntArray(1),129,128)}.exceptionOrNull() is IllegalArgumentException)
    println("RasterIndex: 226 natural/synthetic views, exact rain visibility, lumen order, and terrain exposure without false clip edges")
}
