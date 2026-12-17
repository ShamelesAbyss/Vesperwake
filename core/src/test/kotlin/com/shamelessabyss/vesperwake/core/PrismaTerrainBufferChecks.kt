package com.shamelessabyss.vesperwake.core

fun checkPrismaTerrainBuffer() {
    // The former renderWorldFrame copy/mask is the reference, not atlas policy.
    fun reference(cells:IntArray,appearance:ByteArray)=cells.copyOf().also { visible ->
        for(i in visible.indices)
            if(visible[i]==Tile.LUMEN.ordinal && appearance[i]==OreVisibility.HIDDEN)
                visible[i]=Tile.STONE.ordinal
    }
    val buffer=PrismaTerrainBuffer()
    val empty=buffer.prepare(IntArray(0),ByteArray(0))
    check(empty.isEmpty() && buffer.prepare(IntArray(0),ByteArray(0))===empty)

    // Every tile ID crossed with every byte flag, including unknown flags/IDs.
    val ids=Tile.entries.map { it.ordinal }+listOf(-1,Int.MIN_VALUE,Int.MAX_VALUE)
    val cells=IntArray(ids.size*256) { ids[it/256] }
    val flags=ByteArray(cells.size) { (it%256).toByte() }
    val originalCells=cells.copyOf()
    val originalFlags=flags.copyOf()
    val first=buffer.prepare(cells,flags)
    check(first!==cells && first.contentEquals(reference(cells,flags)))
    check(cells.contentEquals(originalCells) && flags.contentEquals(originalFlags))
    // New arrays of equal length must still reuse scratch and recompute all cells.
    repeat(64) { pass ->
        val next=IntArray(cells.size) { ids[(it+pass)%ids.size] }
        val appearance=ByteArray(next.size) { ((it+pass)%3).toByte() }
        val before=next.copyOf()
        val appearanceBefore=appearance.copyOf()
        val result=buffer.prepare(next,appearance)
        check(result===first && result.contentEquals(reference(next,appearance)))
        check(next.contentEquals(before) && appearance.contentEquals(appearanceBefore))
    }
    // Same identities, modified contents: no identity cache or stale concealed ore.
    cells.fill(Tile.LUMEN.ordinal); flags.fill(OreVisibility.HIDDEN)
    check(buffer.prepare(cells,flags)===first && first.all { it==Tile.STONE.ordinal })
    flags.fill(OreVisibility.NATURAL)
    check(buffer.prepare(cells,flags)===first && first.all { it==Tile.LUMEN.ordinal })
    flags.fill(OreVisibility.INSTALLED)
    check(buffer.prepare(cells,flags)===first && first.all { it==Tile.LUMEN.ordinal })
    cells.fill(Tile.AIR.ordinal); flags.fill(OreVisibility.HIDDEN)
    check(buffer.prepare(cells,flags)===first && first.all { it==Tile.AIR.ordinal })

    fun rejected(input:IntArray,appearance:ByteArray) {
        val retained=first.copyOf()
        val before=input.copyOf(); val flagsBefore=appearance.copyOf()
        check(runCatching { buffer.prepare(input,appearance) }.exceptionOrNull() is IllegalArgumentException)
        check(first.contentEquals(retained))
        check(input.contentEquals(before) && appearance.contentEquals(flagsBefore))
        check(buffer.prepare(cells,flags)===first) // Failure must not replace scratch.
    }
    rejected(IntArray(1),ByteArray(0))
    rejected(IntArray(0),ByteArray(1))
    rejected(IntArray(128*128+1),ByteArray(128*128+1))
    rejected(IntArray(128*128+1),ByteArray(1))

    var previous=first
    for(size in intArrayOf(128*128,1,1024,0,128*128,3,0)) {
        val input=IntArray(size) { Tile.LUMEN.ordinal }
        val appearance=ByteArray(size) { (it%3).toByte() }
        val result=buffer.prepare(input,appearance)
        check(result.size==size && result!==previous && result!==input)
        check(result.contentEquals(reference(input,appearance)))
        check(buffer.prepare(input.copyOf(),appearance.copyOf())===result)
        previous=result
    }
    println("PrismaTerrainBuffer: reference parity, all tile IDs/byte flags, immutable inputs, reuse, in-place edits, atomic rejection, bounded exact grow/shrink")
}
