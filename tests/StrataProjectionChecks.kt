// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Host projection test. Feed the Kotlin encoder a single RRT1 cut face
 * over a live C4 tile. The private presentation data never enters a save. */
fun main() {
    val cols=16
    val rows=28
    val at=12*cols+8
    val tiles=IntArray(cols*rows)
    val field=ByteArray(tiles.size*2)
    val layers=IntArray(112)
    val panel=RootsPanel(2,IntArray(28),IntArray(0),layers)
    val batch=LumenQuadBatch(20)
    fun project(tag:Int,id:Int,bed:Int,snapshot:ByteArray?=field):Int{
        batch.clear()
        layers[8*7+3]=tag
        tiles[at]=id
        field[at]=((bed shl 3) or id).toByte()
        panel.soil(batch,320f,250f,8.0,12.0,24f,8.0,12.0,tiles,cols,rows,0,0,4L,snapshot)
        check(batch.dropped==0)
        return batch.count
    }
    for(tag in 1..17) {
        if(tag!=14)check(project(tag,0,1)==0)
        check(project(tag,4,4)==0)
    }
    check(project(18,0,1)>0)
    check(project(14,2,7)>0)
    check(project(9,2,7) in 3..4)
    check(batch.floats[11]<.25f && batch.floats[15]<.25f)
    check(project(9,2,0,null)==5 && batch.floats[11]>.5f)
    check(project(16,0,0)>0 && batch.floats[11]<.25f)
    check(project(16,0,0,null)>0 && batch.floats[11]>.5f)
    check(project(16,0,0,ByteArray(1))>0)
    println("STRATA_PROJECTION_PASS wet cells, Lumen, walls, braces, sand, dry backing and legacy fallback")
}
