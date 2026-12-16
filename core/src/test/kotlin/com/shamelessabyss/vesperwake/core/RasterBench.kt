package com.shamelessabyss.vesperwake.core

private const val COLS=48
private const val ROWS=28
private const val FRAMES=240
private const val DATA_SETS=30
private val lume=Tile.LUMEN.ordinal

private fun sampleSet():Array<IntArray> = Array(DATA_SETS) { step ->
    val world=Sandbox.begin(step*31L+8L)
    val left=-24+step*9
    val top=-9+step%7
    IntArray(COLS*ROWS) { i->world.tile(left+i%COLS,top+i/COLS).ordinal }
}
private fun trace(sets:Array<IntArray>,new:Boolean):Pair<Long,Long> {
    var checksum=1L
    var cached:RasterIndex?=null
    val t0=System.nanoTime()
    for(frame in 0 until FRAMES) {
        val tiles=sets[frame/8]
        if(new) {
            if(frame%8==0) cached=RasterIndex.build(tiles,COLS,ROWS)
            val index=checkNotNull(cached)
            for(i in 0 until index.oreCount) checksum=checksum*31+index.oreIndex(i)
        } else {
            for(i in tiles.indices) if(tiles[i]==lume) checksum=checksum*31+i
        }
        for(drop in 0 until 48) {
            val col=(drop*13+frame*3)%COLS
            val row=(drop*7+frame*5)%ROWS
            val visible=if(new) checkNotNull(cached).rainReaches(col,row) else {
                var seen=true
                for(yy in row downTo 0) if(tiles[yy*COLS+col]!=0) { seen=false; break }
                seen
            }
            checksum=checksum*31+(if(visible)1 else 0)
        }
    }
    return System.nanoTime()-t0 to checksum
}
fun main() {
    val g=sampleSet(); val raw=LongArray(21); val indexed=LongArray(21)
    var hash=0L
    for(i in -8..20) {
        val a:Pair<Long,Long>;val b:Pair<Long,Long>
        if(i%2==0){a=trace(g,false);b=trace(g,true)} else {b=trace(g,true);a=trace(g,false)}
        check(a.second==b.second)
        if(i>=0){raw[i]=a.first;indexed[i]=b.first;hash=a.second}
    }
    raw.sort();indexed.sort()
    println("workload 240 frames, 30 real terrain views, 48 rain probes per frame, 8 warmups, 21 paired trials, digest=$hash, JDK=${System.getProperty("java.version")} ${System.getProperty("os.arch")}")
    println("old_ns p50=${raw[10]} p95=${raw[19]}; indexed_ns p50=${indexed[10]} p95=${indexed[19]}")
}
