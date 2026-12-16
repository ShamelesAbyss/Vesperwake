package com.shamelessabyss.vesperwake.core

private fun checkAccess() {
    val d=LivingWorldDescriptor(LivingWorldDescriptor.Size.TINY,42L)
    val p=LivingWorldPlan(d,RegionCaves.VERSION,RegionAnomalies.Mode.GLASSBLIGHT)
    val a=LivingChunkAccess(p,2)
    fun counts(h:Long,m:Long,e:Long,n:Int)=check(a.stats()==LivingChunkAccess.Stats(h,m,e,n))
    counts(0,0,0,0)
    val left=a.chunk(-1,0); val center=a.chunk(0,0)
    counts(0,2,0,2)
    check(a.tile(-1,0)==p.tile(-1,0)); counts(1,2,0,2)
    a.chunk(1,0); counts(1,3,1,2)
    check(left===a.chunk(-1,0)); counts(2,3,1,2)
    val reloaded=a.chunk(0,0); check(center!==reloaded); counts(2,4,2,2)
    for(y in 0..31) for(x in 0..31) check(reloaded[x,y]==center[x,y] && center[x,y]==p.tile(x,y))
    check(runCatching{a.tile(Int.MIN_VALUE,0)}.exceptionOrNull() is IllegalArgumentException)
    check(runCatching{a.chunk(d.size.right+1,0)}.exceptionOrNull() is IllegalArgumentException)
    counts(2,4,2,2)
    val thin=LivingChunkAccess(p,1)
    for((x,y) in listOf(-1 to -1,0 to 0,-1 to -1,0 to 0)) check(thin.tile(x,y)==p.tile(x,y))
    check(thin.stats()==LivingChunkAccess.Stats(0,4,3,1))
    val full=LivingChunkAccess(p,32)
    for(j in 0 until 40) {
        val cx=d.size.left+j%d.size.columns; val cy=d.size.top+j/d.size.columns
        check(full.chunk(cx,cy)[0,0]==p.tile(cx*32,cy*32))
    }
    check(full.stats()==LivingChunkAccess.Stats(0,40,8,32))
    check(runCatching{LivingChunkAccess(p,0)}.exceptionOrNull() is IllegalArgumentException)
    check(runCatching{LivingChunkAccess(p,33)}.exceptionOrNull() is IllegalArgumentException)
}

fun main() {
    checkAccess()
    val plan=LivingWorldPlan(LivingWorldDescriptor(LivingWorldDescriptor.Size.HUGE,42L),
        RegionCaves.VERSION,RegionAnomalies.Mode.HUSHWELL)
    val addresses=(0 until 1024).map { i-> (i%4-2) to ((i/4)%3-1) }
    fun walk(loader:(Int,Int)->LivingWorldPlan.Chunk):Long {
        var hash=17L
        for((i,address) in addresses.withIndex()) {
            val c=loader(address.first,address.second)
            val a=c[i%32,(i/32)%32]
            hash=hash*37+a.stratum.ordinal+a.signal.crustPotential+a.signal.dampingPotential
        }
        return hash
    }
    repeat(3) {
        val cache=LivingChunkAccess(plan,16)
        check(walk(plan::chunk)==walk(cache::chunk))
    }
    val direct=mutableListOf<Long>()
    val cached=mutableListOf<Long>()
    var proof=0L
    repeat(9) { round ->
        val cache=LivingChunkAccess(plan,16)
        fun test(loader:(Int,Int)->LivingWorldPlan.Chunk, collection:MutableList<Long>):Long {
            val start=System.nanoTime()
            val h=walk(loader)
            collection.add(System.nanoTime()-start)
            return h
        }
        val a:Long; val b:Long
        if(round%2==0) {
            a=test(plan::chunk,direct); b=test(cache::chunk,cached)
        } else {
            b=test(cache::chunk,cached); a=test(plan::chunk,direct)
        }
        check(a==b)
        check(cache.stats()==LivingChunkAccess.Stats(1012,12,0,12))
        proof=a
    }
    println("LIVING_LRU_PASS: caps 1/2/32; 1024 requests=12 misses, 1012 hits; digest=$proof")
    println("Preview host only, median of 9: uncached-ms=${direct.sorted()[4]/1e6} cached-ms=${cached.sorted()[4]/1e6}")
}
