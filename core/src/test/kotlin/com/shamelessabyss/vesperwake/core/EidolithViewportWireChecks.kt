package com.shamelessabyss.vesperwake.core

fun main(args: Array<String>) {
    val wire = EidolithViewportWire()
    val tiles = intArrayOf(Tile.AIR.ordinal,Tile.LUMEN.ordinal,Tile.LUMEN.ordinal,
        Tile.BEDROCK.ordinal,Tile.STONE.ordinal,Tile.LUMEN.ordinal)
    val ore = byteArrayOf(0,0,1,0,0,2)
    val packet = wire.prepare(-17,65,3,2,tiles,ore)
    check(args.size == 1)
    val golden = java.io.File(args[0]).readText(Charsets.US_ASCII).trim()
    check(golden == "45444c3103000200efffffff41000000000004000401050003000402")
    val expected = golden.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    check(packet.snapshot().contentEquals(expected))
    val out = ByteArray(64) { 0x2a }
    packet.copyInto(out,7)
    check(out.copyOfRange(7,7+expected.size).contentEquals(expected))
    check(out[6] == 0x2a.toByte() && out[7+expected.size] == 0x2a.toByte())
    fun rejected(case: () -> Unit) {
        check(runCatching(case).exceptionOrNull() is IllegalArgumentException)
        check(packet.snapshot().contentEquals(expected))
    }
    rejected { wire.prepare(Int.MAX_VALUE,65,3,2,tiles,ore) }
    rejected { wire.prepare(-17,Int.MAX_VALUE,3,2,tiles,ore) }
    rejected { wire.prepare(0,0,129,1,tiles,ore) }
    rejected { wire.prepare(0,0,3,2,tiles.copyOf(5),ore) }
    rejected { wire.prepare(0,0,3,2,tiles,ore.clone().also { it[0]=1 }) }
    rejected { wire.prepare(0,0,3,2,tiles,ore.clone().also { it[1]=-1 }) }
    rejected { wire.prepare(0,0,3,2,tiles.clone().also { it[2]=-1 },ore) }
    check(wire.prepare(Int.MAX_VALUE-1,Int.MIN_VALUE,1,1,intArrayOf(Tile.AIR.ordinal),byteArrayOf(0)) === packet)
    check(packet.size == 18)
    val cells=128*128
    check(wire.prepare(-128,-128,128,128,IntArray(cells) { Tile.STONE.ordinal },ByteArray(cells)).size
        == EidolithViewportWire.MAX_BYTES)
    println("EIDOLITH_VIEWPORT_WIRE_PASS: stable little-endian fixture; atomic rejection; bounded buffer reuse")
}
