package com.shamelessabyss.vesperwake.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.system.measureNanoTime

private data class Case(val world:Sandbox,val intent:MobileIntent,val strength:Double)
@Volatile private var sink=0L

private fun makeWorlds(): List<Sandbox> {
    fun surface(w:Sandbox,x:Int)=(1..18).first{w.tile(x,it)==Tile.MOSS}
    val seed=(0L..1024L).first { s -> val w=Sandbox(s); (-3..3).all{surface(w,it)==surface(w,0)} }
    val earned=Sandbox.begin(seed)
    repeat(40){earned.tick()}
    val surface=surface(earned,-2)
    for(y in surface..surface+2) {
        val steps=earned.requiredMiningTicks(earned.tile(-2,y))
        check(steps>0)
        repeat(steps){ n ->
            check(earned.workMine(-2,y)==if(n==steps-1) MineResult.MINED else MineResult.WORKING)
            earned.tick()
        }
    }
    check(earned.craft(Recipe.PRESS_STONE) && earned.count(Tile.MOSS)==1 && earned.count(Tile.STONE)==1)
    return listOf(earned)+listOf(-117L,-8L,0L,6L,8L,9L,42L,237019L).map { s ->
        Sandbox.begin(s).also { w -> repeat(40){w.tick()} }
    }
}

private fun cellHash(cell:ToolRay.Cell?):Long=if(cell==null) -1L else (cell.x*1315423911L) xor cell.y.toLong()

fun main() {
    val worlds=makeWorlds()
    val baseline=worlds.map{it.encode()}
    val work=worlds.flatMap { w -> (0 until 128).map { i ->
        val a=2*PI*i/128
        Case(w,MobileIntent(aimX=cos(a),aimY=sin(a),aimActive=true),when(i%4){0->.25;1->.45;2->.65;else->.95})
    } }
    val outcomes=mutableMapOf<CampBuildStatus,Int>()
    var none=0
    for(c in work) {
        val w=c.world
        val ray=ToolRay.trace(w.x,w.y,c.intent.aimX,c.intent.aimY,c.strength,w::tile).build
        val forecast=CampFootprintPreview.read(w,c.intent,c.strength,0L)
        check(ray==forecast?.left)
        if(ray==null) none++ else {
            checkNotNull(forecast)
            val status=w.campBuildCheck(ray.x,ray.y)
            check(forecast.right==ToolRay.Cell(ray.x+1,ray.y) && forecast.status==status)
            outcomes[status]=(outcomes[status]?:0)+1
        }
    }
    check(outcomes.getOrDefault(CampBuildStatus.READY,0)>0)
    check(worlds.indices.all { worlds[it].encode().contentEquals(baseline[it]) })
    val iterations=40
    val trialCount=25
    fun run(preview:Boolean):Long {
        var sum=0L
        val elapsed=measureNanoTime {
            repeat(iterations) {
                for(c in work) {
                    val w=c.world
                    val cell=if(preview) CampFootprintPreview.read(w,c.intent,c.strength,0L)?.left
                        else ToolRay.trace(w.x,w.y,c.intent.aimX,c.intent.aimY,c.strength,w::tile).build
                    sum=sum*31+cellHash(cell)
                }
            }
        }
        sink=sum
        return elapsed
    }
    repeat(12) { run(false); val a=sink; run(true);check(a==sink) }
    val baselineNanos=LongArray(trialCount)
    val previewNanos=LongArray(trialCount)
    repeat(trialCount) { i ->
        if(i%2==0) { baselineNanos[i]=run(false); val a=sink; previewNanos[i]=run(true);check(a==sink) }
        else { previewNanos[i]=run(true);val a=sink;baselineNanos[i]=run(false);check(a==sink) }
    }
    check(worlds.indices.all { worlds[it].encode().contentEquals(baseline[it]) })
    fun p(values:LongArray,n:Int)=values.sortedArray()[n]/(work.size*iterations.toDouble())
    println("cases=${work.size} worlds=${worlds.size} no_anchor=$none forecast_outcomes=$outcomes passes=$trialCount calls_per_pass=${work.size*iterations}")
    println("ray_only_p50_ns=${p(baselineNanos,12)} ray_only_p95_ns=${p(baselineNanos,23)} paired_preview_p50_ns=${p(previewNanos,12)} paired_preview_p95_ns=${p(previewNanos,23)}")
    println("ray_only_fork_raw_ns=${baselineNanos.joinToString(",")}")
    println("paired_preview_fork_raw_ns=${previewNanos.joinToString(",")}")
    println("CAMP_PREVIEW_COST_ORACLE_PASS; equal targets, exact worker verdicts, unchanged world bytes; host diagnostic only")
}
