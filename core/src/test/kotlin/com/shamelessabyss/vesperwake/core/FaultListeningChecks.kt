package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32

fun checkFaultListening() {
    val raw=Sandbox.begin(4L).encode()
    val b=ByteBuffer.wrap(raw)
    val face=-219; val row=53
    fun checksum() { b.putInt(raw.size-4,CRC32().apply { update(raw,0,raw.size-4) }.value.toInt()) }
    b.putDouble(16,face-.5).putDouble(24,row+.2775)
    checksum()
    check(Sandbox.decode(raw).prospectSeam(face,row,1,0)==null)
    b.put(raw.size-5,1); checksum()
    val w=Sandbox.decode(raw)
    val mark=SeamProspect(face+1,row)
    check(w.prospectSeam(face,row,1,0)==mark && w.encode().contentEquals(raw))
    check(w.prospectSeam(face,row,1,1)==null && w.prospectSeam(face,row,-1,0)==null)
    check(w.prospectSeam(Int.MAX_VALUE,row,1,0)==null)
    check(Sandbox.decode(w.encode()).prospectSeam(face,row,1,0)==mark)
    fun mine(expected:Tile,expectedX:Int) {
        val steps=w.requiredMiningTicks(expected)
        repeat(steps) { i ->
            val ray=checkNotNull(ToolRay.trace(w.x,w.y,1.0,0.0,1.0,w::tile).mine)
            check(ray.x==expectedX && ray.y==row && w.tile(ray.x,ray.y)==expected)
            check(w.workMine(ray.x,ray.y)==if(i+1==steps) MineResult.MINED else MineResult.WORKING)
            w.tick()
        }
    }
    check(w.count(Tile.LUMEN)==0)
    mine(Tile.STONE,face)
    check(w.prospectSeam(face,row,1,0)==null)
    mine(Tile.LUMEN,mark.x)
    check(w.count(Tile.LUMEN)==1)
    check(Sandbox.decode(w.encode()).count(Tile.LUMEN)==1)
    println("Fault Listening: real natural seam, fixed-tick ray mining and save-reload passed")
}
