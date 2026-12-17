package com.shamelessabyss.vesperwake.core

/**
 * EDL1 renderer handoff. This is display data, not a world/save format. All integers are
 * little-endian. Offsets 0–3 = ASCII EDL1, 4/6 = u16 dimensions, 8/12 = i32 origin,
 * then two bytes per cell (stable material id, ore visibility) in row-major order.
 */
class EidolithViewportWire {
    private val scratch = ByteArray(MAX_BYTES)

    class Packet internal constructor(internal val storage: ByteArray) {
        var size: Int = 0
            internal set
        /** For tests or stable interchange only; hot consumers can use [copyInto]. */
        fun snapshot(): ByteArray = storage.copyOf(size)
        fun copyInto(destination: ByteArray, offset: Int = 0) {
            require(offset in 0..destination.size && size <= destination.size-offset)
            storage.copyInto(destination, offset, 0, size)
        }
    }

    private val packet = Packet(scratch)

    /**
     * Returns a borrowed view valid until the next successful call on this render lane.
     * A rejected input never mutates the previously valid packet.
     */
    fun prepare(left: Int, top: Int, width: Int, height: Int, tiles: IntArray, ore: ByteArray): Packet {
        require(width in 1..MAX_AXIS && height in 1..MAX_AXIS)
        require(left.toLong()+width <= Int.MAX_VALUE && top.toLong()+height <= Int.MAX_VALUE)
        val cells = width*height
        require(tiles.size == cells && ore.size == cells)
        for (i in 0 until cells) {
            require(tiles[i] in TILE_WIRE.indices)
            require(ore[i] in OreVisibility.HIDDEN..OreVisibility.INSTALLED)
            require(tiles[i] == Tile.LUMEN.ordinal || ore[i] == OreVisibility.HIDDEN)
        }
        scratch[0] = 69 // E
        scratch[1] = 68 // D
        scratch[2] = 76 // L
        scratch[3] = 49 // 1
        writeLe(4,width,2); writeLe(6,height,2)
        writeLe(8,left,4); writeLe(12,top,4)
        for (i in 0 until cells) {
            val at = 16 + i*2
            scratch[at] = TILE_WIRE[tiles[i]]
            scratch[at+1] = ore[i]
        }
        packet.size = 16 + cells*2
        return packet
    }

    private fun writeLe(offset: Int, value: Int, count: Int) {
        for (i in 0 until count) scratch[offset+i] = (value ushr (i*8)).toByte()
    }

    companion object {
        const val MAX_AXIS = 128
        const val MAX_BYTES = 16 + MAX_AXIS*MAX_AXIS*2
        private val TILE_WIRE = ByteArray(Tile.entries.size) { i ->
            when (Tile.entries[i]) {
                Tile.AIR -> 0; Tile.MOSS -> 1; Tile.EARTH -> 2
                Tile.STONE -> 3; Tile.LUMEN -> 4; Tile.BEDROCK -> 5
            }
        }
    }
}
