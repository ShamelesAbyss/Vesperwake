package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.floor

private const val TICKS=240
private const val W=48
private const val H=28
private data class Pocket(val bytes:ByteArray,val x:Int,val y:Int,val ex:Int,val ey:Int)
private data class Result(val ns:Long,val digest:Long,val after:ByteArray,val cells:Int,val repeatKeys:Int)

private fun fixture():Pocket {
    for(seed in 0L..63L) {
        val world=Sandbox.begin(seed)
        for(y in 18..120) for(x in -90..90) {
            fun supported(c:Int)=world.tile(c,y-2)==Tile.AIR && world.tile(c,y-1)==Tile.AIR && world.tile(c,y)==Tile.STONE
            if(!supported(x)||!supported(x+1)) continue
            val ceiling=(y-4..y-3).firstOrNull { world.tile(x,it)==Tile.STONE } ?: continue
            val bytes=world.encode()
            ByteBuffer.wrap(bytes).putDouble(16,x+.5).putDouble(24,y-.73)
                .putInt(bytes.size-4,CRC32().apply{update(bytes,0,bytes.size-4)}.value.toInt())
            Sandbox.decode(bytes)
            return Pocket(bytes,x,y,x,ceiling)
        }
    }
    error("No valid supported cave fixture")
}

private fun run(p:Pocket,cached:Boolean):Result {
    val g=Sandbox.decode(p.bytes); val light=CaveLightWindow()
    var sum=1L; var direction=1; var repeated=0
    var xmin=Int.MAX_VALUE;var xmax=Int.MIN_VALUE
    var lastX=Int.MIN_VALUE;var lastY=Int.MIN_VALUE;var revision=-1L
    val start=System.nanoTime()
    repeat(TICKS) { i ->
        if(g.x>=p.x+1.45) direction=-1
        if(g.x<=p.x+.55) direction=1
        g.tick(Input(move=direction))
        // Deliberately invoke the authoritative edit commit at a fixed tick.
        // This isolates cache invalidation, not the interactive mining UI.
        if(i==100) check(g.mine(p.ex,p.ey))
        val x=floor(g.x).toInt(); val y=floor(g.y).toInt()
        xmin=minOf(xmin,x);xmax=maxOf(xmax,x)
        if(lastX==x && lastY==y && revision==g.terrainEpoch) repeated++
        lastX=x; lastY=y; revision=g.terrainEpoch
        val left=x-W/2; val top=y-H/2
        val f=if(cached) light.sample(g,left,top,W,H) else CaveLight.sample(g,left,top,W,H)
        repeat(50){j->sum=sum*31+f.at(left+(i+j*7)%W,top+(i+j*j)%H)}
    }
    return Result(System.nanoTime()-start,sum,g.encode(),xmax-xmin+1,repeated)
}

fun main() {
    val p=fixture()
    val uncached=LongArray(21);val cached=LongArray(21)
    var reference:Result?=null
    for(i in -8..20) {
        val a:Result;val b:Result
        if(i%2==0){a=run(p,false);b=run(p,true)} else {b=run(p,true);a=run(p,false)}
        check(a.digest==b.digest && a.after.contentEquals(b.after) && a.cells>=2 && a.repeatKeys>0)
        check(a.repeatKeys==b.repeatKeys && a.cells==b.cells)
        reference?.let{check(it.digest==a.digest && it.after.contentEquals(a.after))}
        reference=a
        if(i>=0){uncached[i]=a.ns;cached[i]=b.ns}
    }
    val evidence=checkNotNull(reference)
    println("seed=${Sandbox.decode(p.bytes).seed} cave=${p.x},${p.y} edit=${p.ex},${p.ey} JDK=${System.getProperty("java.version")} arch=${System.getProperty("os.arch")} ticks=$TICKS viewport=${W}x$H columns=${evidence.cells} repeatKeys=${evidence.repeatKeys} digest=${evidence.digest} warmup=8 samplePairs=21")
    for((label,timing) in listOf("uncached" to uncached,"cached" to cached)) {
        timing.sort()
        println("$label p50_ns=${timing[10]} p95_ns=${timing[19]}")
    }
}
