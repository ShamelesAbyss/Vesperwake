// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

fun main() {
    verifyLayers()
    // 540 px, 216 dpi. The old 42% arrival allowance drew into Market.
    check(stackArrival(540,1.35f,388.8f,14f))
    check(!stackArrival(988,1.35f,461.7f,20f))
    for (scale in listOf(1f,1.35f,2f,2.625f,3f)) for (width in 300..1280 step 5) {
        val px = (width*scale).toInt()
        val panel = minOf(px-8*scale, maxOf(288*scale, minOf(342*scale,px*.47f)))
        for (label in 5..28) if (!stackArrival(px,scale,panel,label.toFloat())) {
            check(px-10*scale-label*10*scale-4*scale >= panel+4*scale)
        }
    }
    val cache = PublishedTerrain()
    val expected = PrismaTerrainBuffer()
    for (n in listOf(1, 63, 64, 65, 981, 2048, 16384)) {
        val tiles = IntArray(n) { it % 5 }
        val native = ByteArray(n + 3) { (it % 5).toByte() }
        check(FieldTerrain.classicOverride(tiles, native, n) == null)
        val before = tiles.last()
        native[n-1] = if (before == Tile.LUMEN.ordinal) 0 else Tile.LUMEN.ordinal.toByte()
        check(FieldTerrain.classicOverride(tiles, native, n-1) == null)
        check(FieldTerrain.classicOverride(tiles, ByteArray(0), n) == null)
        val unique = checkNotNull(FieldTerrain.classicOverride(tiles, native, n))
        val saved = unique.last()
        native.fill(0x7f)
        check(unique.last() == saved && saved != before && tiles.last() == before)
        val hidden = ByteArray(n)
        val exposed = ByteArray(n) { OreVisibility.NATURAL }
        val installed = ByteArray(n) { OreVisibility.INSTALLED }
        for (state in listOf(tiles, unique, tiles.copyOf())) {
            for (appearance in listOf(hidden, exposed, installed, hidden)) {
                val want = expected.prepare(state, appearance)
                val first = cache.read(state, appearance)
                check(first.contentEquals(want))
                repeat(240) { check(cache.read(state, appearance) === first) }
                check(runCatching { cache.read(state, ByteArray(n-1)) }.isFailure)
                check(cache.read(state, appearance).contentEquals(want))
            }
        }
    }
    check(cache.hits == 84L*241 && cache.fills == 84L)
    println("Field terrain passed ${cache.hits} reuses, ${cache.fills} refreshed masks, partial and delayed classic reads")
}

// Compare delayed, immutable worker frames with the former display path. Includes
// unlit lamps, hidden ore, water fill levels, Classic and C4, and the full 128² cut.
private fun verifyLayers() {
    val random = kotlin.random.Random(30044)
    val original = PrismaTerrainBuffer()
    var checked = 0
    var held: TerrainLayers? = null
    var oldIds = ShortArray(0)
    var oldLight = ByteArray(0)
    for ((cols,rows) in listOf(1 to 1,1 to 64,63 to 1,25 to 56,54 to 31,86 to 62,128 to 128)) {
        repeat(40) { turn ->
            val count = cols*rows
            val left = -791+turn
            val top = turn*3-50
            val actual = IntArray(count) { random.nextInt(6) }
            val saved = actual.copyOf()
            val appearance = ByteArray(count) { random.nextInt(3).toByte() }
            val field = if(turn%3 == 0) null else random.nextBytes(2*count)
            val lamps = ByteArray(count) { random.nextInt(16).toByte() }
            val visibility = PrismaVisibilityMask(BooleanArray(count) { lamps[it].toInt() > 0 })
            val heights = IntArray(cols) { random.nextInt(-20,21) }
            val profile = if(turn%2 == 0) StrataSlice(left, heights) else null
            val lit = LightField(left,top,cols,rows,lamps)
            val next = TerrainLayers.prepare(actual,appearance,field,left,top,cols,rows,lit,visibility,profile)
            held?.let { check(it.ids.contentEquals(oldIds) && it.light.contentEquals(oldLight)) }
            check(actual.contentEquals(saved))
            val view = original.prepare(actual,appearance)
            check(next.masked.contentEquals(view))
            for (i in actual.indices) {
                val x = i%cols
                val y = i/cols
                val mat = view[i]
                val bed = ((field?.get(i)?.toInt() ?: 0) and 255) ushr 3
                val second = (field?.get(count+i)?.toInt() ?: 0) and 255
                val sky = if (top+y >= 1+(profile?.elevation(x) ?: 13)) 128 else 0
                check((next.light[i].toInt() and 255) == lamps[i].toInt()+sky+(second%8)*16)
                val sprite = when {
                    mat == 0 -> -1
                    mat == Tile.LUMEN.ordinal && !PrismaAtlas.isOreVisible(view,cols,rows,x,y,visibility) -> {
                        var mask = 0
                        if(y==0 || view[i-cols]==mat) mask+=1
                        if(x==cols-1 || view[i+1]==mat) mask+=2
                        if(y==rows-1 || view[i+cols]==mat) mask+=4
                        if(x==0 || view[i-1]==mat) mask+=8
                        PrismaAtlas.terrainId(mat,mask,PrismaAtlas.variant(left+x,top+y,mat))
                    }
                    else -> PrismaAtlas.terrainId(mat,PrismaAtlas.mask(view,cols,rows,x,y,visibility),
                        PrismaAtlas.variant(left+x,top+y,mat))
                }
                val expected = if (mat==Tile.LUMEN.ordinal || bed==0) sprite else {
                    val cut = y>0 && (field!![i-cols].toInt() and 255)/8 != bed
                    val wet = (second/8)%16
                    val slot = if (bed==1 && wet>0 && mat==0) 239+wet else sprite and 255
                    16384+(if(cut)8192 else 0)+bed*256+slot
                }
                check(next.ids[i].toInt()==expected)
                checked++
            }
            held=next
            oldIds=next.ids.copyOf()
            oldLight=next.light.copyOf()
        }
    }
    println("Published terrain verified $checked atlas and illumination pairs across 280 delayed snapshots")
}
