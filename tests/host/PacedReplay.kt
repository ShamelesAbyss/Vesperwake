package com.shamelessabyss.vesperwake.core

import java.lang.management.ManagementFactory
import java.security.MessageDigest
import java.util.concurrent.locks.LockSupport
import kotlin.math.cos
import kotlin.math.sin

/** Realtime CPU host check, not Android scheduling or rendering. */
fun main(args:Array<String>) {
    val steps=args.firstOrNull()?.toIntOrNull() ?: 21_600
    require(steps in 60..21_600)
    val period=16_666_667L
    val seed=-117L
    val uninterrupted=Sandbox.begin(seed)
    var restored=Sandbox.begin(seed)
    var checks=0; var previews=0; var mined=0; var placed=0; var crafted=0
    val work=LongArray(steps); val late=LongArray(steps)
    val memory=ManagementFactory.getMemoryMXBean()
    val initialHeap=memory.heapMemoryUsage.used
    var maxSampledHeap=initialHeap
    val start=System.nanoTime()

    fun step(w:Sandbox,i:Int,forecast:Boolean):Triple<Int,Boolean,Boolean> {
        val phase=i%256
        val direction=if((i/256)%2==0) 1 else -1
        val axis=when(phase) { in 128..200 -> direction*.65 ; else->0.0 }
        w.tick(Input(jump=phase==155,moveAxis=axis))
        val trace=when {
            phase<96 -> ToolRay.trace(w.x,w.y,if(i/256%3==0) 0.0 else direction*.5,1.0,.75,w::tile)
            phase==110 -> ToolRay.trace(w.x,w.y,direction.toDouble(),-.3,.6,w::tile)
            else -> null
        }
        val mine=if(phase<96) {
            trace?.mine?.let { if(w.workMine(it.x,it.y)==MineResult.MINED) 1 else 0 } ?:0
        } else { w.cancelMining();0 }
        val place=(phase==110 && w.count(Tile.EARTH)>0 && trace?.build?.let { w.place(it.x,it.y,Tile.EARTH) }==true)
        val craft=(phase==111 && w.craft(Recipe.PRESS_STONE))
        if(forecast && phase in 202..221) {
            val radians=(phase-202)*.22 - 1.1
            val aim=MobileIntent(aimX=cos(radians)*direction,aimY=sin(radians),aimActive=true)
            val projected=CampFootprintPreview.read(w,aim,.65,(i/256).toLong())
            val anchor=ToolRay.trace(w.x,w.y,aim.aimX,aim.aimY,.65,w::tile).build
            check(projected?.left==anchor)
            if(projected!=null) {
                check(projected.status==w.campBuildCheck(projected.left.x,projected.left.y))
                check(projected.matches(w.clockTicks,w.terrainEpoch,w.x,w.y,aim,.65,(i/256).toLong()))
                previews++
            }
        }
        return Triple(mine,place,craft)
    }
    fun checkSave() {
        uninterrupted.cancelMining(); restored.cancelMining()
        val a=uninterrupted.encode()
        val b=restored.encode()
        check(a.contentEquals(b) && a.size<=Sandbox.MAX_SAVE_LENGTH)
        restored=Sandbox.decode(b)
        check(restored.encode().contentEquals(a))
        checks++
    }
    for(i in 0 until steps) {
        val target=start+(i+1)*period
        var left=target-System.nanoTime()
        while(left>0) { LockSupport.parkNanos(left); left=target-System.nanoTime() }
        val begin=System.nanoTime()
        late[i]=(begin-target).coerceAtLeast(0L)
        val a=step(uninterrupted,i,false)
        val b=step(restored,i,true)
        check(a==b && uninterrupted.x==restored.x && uninterrupted.y==restored.y &&
            uninterrupted.clockTicks==restored.clockTicks)
        mined+=a.first; placed+=if(a.second)1 else 0; crafted+=if(a.third)1 else 0
        if((i+1)%1024==0) checkSave()
        if(i%600==599) maxSampledHeap=maxOf(maxSampledHeap,memory.heapMemoryUsage.used)
        work[i]=System.nanoTime()-begin
    }
    checkSave()
    val elapsed=System.nanoTime()-start
    check(elapsed>=steps*period)
    val world=uninterrupted.encode()
    val sha=MessageDigest.getInstance("SHA-256").digest(world).joinToString(""){"%02x".format(it)}
    fun percentile(values:LongArray,n:Double)=values.sortedArray()[(n*values.lastIndex).toInt()]
    println("wallNs=$elapsed ticksPerLane=$steps targetPeriodNs=$period comparedCheckpoints=$checks exercisedReadOnlyCampForecasts=$previews")
    println("seed=$seed mined=$mined placed=$placed crafted=$crafted saveBytes=${world.size} sourceSaveSHA256=$sha")
    println("hostDualLaneWorkP95Ns=${percentile(work,.95)} hostDualLaneWorkP99Ns=${percentile(work,.99)} hostScheduleSlipP95Ns=${percentile(late,.95)} heapInitialBytes=$initialHeap heapMaxSampledBytes=$maxSampledHeap")
    println("PACED_GENESIS_REPLAY_PASS: CPU host only; deterministic gameplay/save, not Android scheduling/rendering")
}
