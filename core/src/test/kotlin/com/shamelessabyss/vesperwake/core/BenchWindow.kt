package com.shamelessabyss.vesperwake.core
fun main() {
    val world = Sandbox(237019)
    val cache = CaveLightWindow()
    val n=128
    fun round(cached:Boolean):Pair<Long,Int> {
        var total=0
        val now=System.nanoTime()
        repeat(n) { t ->
            val f=if(cached) cache.sample(world,-24,-8,48,28) else CaveLight.sample(world,-24,-8,48,28)
            for(i in 0 until 50) total+=f.at((t+i)%48-24, (t+i*i)%28-8)
        }
        return (System.nanoTime()-now) to total
    }
    repeat(5) { round(false); round(true) }
    val old=mutableListOf<Long>();val new=mutableListOf<Long>();var digest=0
    repeat(19) { i ->
        val a:Pair<Long,Int>;val b:Pair<Long,Int>
        if (i%2==0) { a=round(false); b=round(true) } else { b=round(true);a=round(false) }
        check(a.second==b.second);digest=b.second;old.add(a.first);new.add(b.first)
    }
    check(digest>0)
    println("128 stationary 48x28 views, 50 reads per view, checksum=$digest: uncached median=${old.sorted()[9]/1e6}ms; cached median=${new.sorted()[9]/1e6}ms")
}
