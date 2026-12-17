package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32

fun checkFarEastSaveBoundary() {
    val seed=Sandbox.begin(0)
    val startX=999_999.70
    // Place a valid test save near the distant wall without millions of setup ticks.
    fun boundarySave(x:Double,y:Double):ByteArray {
        val bytes=seed.encode()
        ByteBuffer.wrap(bytes).putDouble(16,x).putDouble(24,y)
            .putInt(bytes.size-4,CRC32().apply { update(bytes,0,bytes.size-4) }.value.toInt())
        return bytes
    }
    val ground=seed.groundDatum(999_999)
    val start=Sandbox.decode(boundarySave(startX,ground-.72))
    val allowed=999_999.7200005
    start.tick(Input(moveAxis=(allowed-startX)/.11))
    check(start.x==allowed)
    val checkpoint=start.encode()
    val reopened=Sandbox.decode(checkpoint)
    check(reopened.x==allowed && reopened.encode().contentEquals(checkpoint))
    start.tick(Input(1))
    reopened.tick(Input(1))
    check(start.x==allowed && reopened.encode().contentEquals(start.encode()))
    for(invalid in doubleArrayOf(999_999.720001,1_000_000.0,-999_999.0,Double.NaN))
        check(runCatching { Sandbox.decode(boundarySave(invalid,ground-.72)) }.isFailure)
    println("FAR_EAST_SAVE_PASS: legal analog step reopens byte-exact; wall stays blocked")
}
