package com.shamelessabyss.vesperwake.core
import java.nio.ByteBuffer
import java.util.zip.CRC32

fun checkTwoLights() {
    val build=Sandbox.begin(4)
    val x=(-30..30).first { col ->
        (4..12).any { y -> (col-2..col+1).all { build.tile(it,y)==Tile.MOSS } }
    }
    val sy=(4..12).first { y -> (x-2..x+1).all { build.tile(it,y)==Tile.MOSS } }
    val bytes=build.encode()
    val edit=ByteBuffer.wrap(bytes)
    edit.putDouble(16,x-1.5).putDouble(24,sy-.72)
    edit.putInt(41,1).putInt(49,1).putInt(53,1)
    edit.putInt(bytes.size-4,CRC32().apply { update(bytes,0,bytes.size-4) }.value.toInt())
    val fen=Sandbox.decode(bytes)
    val route=TwoLightsChallenge()
    check(!route.recordCampRest(fen,x,sy-1))
    check(!route.samplePosition(fen))
    check(fen.landmarkAt(x,sy-1)==null)
    check(fen.buildCamp(x,sy-1))
    check(fen.landmarkAt(x,sy-1)==null)
    check(fen.place(x,sy-2,Tile.LUMEN))
    val perch=FieldLandmark(x,sy-1,LandmarkKind.LANTERN_PERCH)
    check(fen.fieldLandmark(x,sy-1)==perch)
    repeat(12) { fen.tick(Input()) }
    check(fen.canRestAtCamp(x,sy-1))
    val safe=GlassbackEncounter()
    check(safe.canPauseAtCamp(fen,x,sy-1,emptyList()))
    val guard=Sighting(2,Species.GLASSBACK,x,sy,Intent.WARN)
    check(!safe.canPauseAtCamp(fen,x,sy-1,listOf(guard)))
    check(!safe.restAtCamp(fen,x,sy-1,emptyList())) // Full resolve needs no damage.
    check(route.recordCampRest(fen,x,sy-1))
    check(!route.recordCampRest(fen,x,sy-1) && !route.complete)
    val saved=fen.encode()
    check(saved.contentEquals(fen.encode()))
    val reload=Sandbox.decode(saved)
    check(reload.fieldLandmark(x,sy-1)==perch)
    check(reload.mine(x,sy-2))
    check(reload.landmarkAt(x,sy-1)==null)
    val steppe=Sandbox.begin(4)
    val arch=requireNotNull(steppe.landmarkAt(269,103))
    check(arch.kind==LandmarkKind.CHIME_ARCH)
    check(Sandbox.decode(steppe.encode()).fieldLandmark(arch.x,arch.y)==arch)
    check(!route.samplePosition(steppe))
    val entry=steppe.encode()
    ByteBuffer.wrap(entry).putDouble(16,arch.x+.5).putDouble(24,arch.y+2.0).putInt(entry.size-4,CRC32().apply { update(entry,0,entry.size-4) }.value.toInt())
    val atArch=Sandbox.decode(entry)
    check(route.samplePosition(atArch) && route.complete)
    check(route.page.observed==TwoLightsChallenge.COMPLETE)
    check(!route.samplePosition(atArch))
    check(steppe.fieldLandmark(Int.MAX_VALUE,0)==null)
    check(steppe.fieldLandmark(0,Int.MIN_VALUE)==null)
    println("Two Lights: real safe full-resolve camp and natural same-seed arch conditions passed")
}
