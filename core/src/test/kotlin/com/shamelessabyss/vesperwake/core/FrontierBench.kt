package com.shamelessabyss.vesperwake.core

fun main() {
    val worlds=Array(16) { Sandbox(it.toLong()+616L) }
    fun round(fast:Boolean):Pair<Long,Long> {
        var sum=0L
        val start=System.nanoTime()
        repeat(128) { i ->
            val w=worlds[i%worlds.size]
            val x=i%49-26; val y=i%23-5
            val image=if(fast) CaveLight.sample(w,x,y,48,28) else ReferenceCaveLight.sample(w,x,y,48,28)
            for(k in 0 until 50) sum+=image.at(x+(k*k+i)%48,y+(k+i)%28)
        }
        return (System.nanoTime()-start) to sum
    }
    repeat(7) { round(false); round(true) }
    val reference=mutableListOf<Long>()
    val frontier=mutableListOf<Long>()
    var checkSum=0L
    repeat(25) { i ->
        val a:Pair<Long,Long>; val b:Pair<Long,Long>
        if(i%2==0) { a=round(false); b=round(true) } else { b=round(true); a=round(false) }
        check(a.second==b.second); checkSum=b.second; reference.add(a.first); frontier.add(b.first)
    }
    check(checkSum>0)
    fun distribution(samples:List<Long>):String {
        val ordered=samples.sorted()
        return "p50=${ordered[12]/1e6}ms p95=${ordered[23]/1e6}ms"
    }
    println("128 moving 48x28 light views; check=$checkSum; sweep ${distribution(reference)}; frontier ${distribution(frontier)}")
}
