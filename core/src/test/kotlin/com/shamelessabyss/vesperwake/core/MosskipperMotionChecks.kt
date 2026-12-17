package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

fun checkMosskipperMotion() {
    checkSparseMosskipperMotion()
    checkGlassbackMotion()
    var natural=0
    for(seed in listOf(-117L,-8L,0L)) {
        val w=Sandbox.begin(seed)
        val motion=MosskipperMotion()
        var last=Wildlife.nearby(w)
        motion.observe(w,last,false)
        repeat(768) {
            w.tick()
            val now=Wildlife.nearby(w)
            val snapshot=w.encode()
            val frame=motion.observe(w,now,false)
            val tick=w.clockTicks
            for(s in now) {
                val x=frame.visualX(s,tick)
                val old=last.firstOrNull{it.id==s.id}
                if(old!=null && old.x!=s.x && x!=s.x.toDouble()) {
                    check(s.species==Species.MOSSKIPPER && old.x.toDouble()==x &&
                        abs(s.x-old.x)==1 && old.ground==s.ground)
                    check(frame.visualX(s,tick+3,.5)==(s.x+old.x)/2.0)
                    check(frame.visualX(s,tick+7)==s.x.toDouble())
                    natural++
                }
            }
            check(w.encode().contentEquals(snapshot))
            last=now
        }
    }
    check(natural>0)
    val w=Sandbox.begin(-117)
    repeat(40){w.tick()}
    val x=kotlin.math.floor(w.x).toInt()
    val y=w.firstWildlifeGround(x)?.y ?: error("no reference soil")
    val a=Sighting(1,Species.MOSSKIPPER,x,y,Intent.FORAGE)
    val b=a.copy(x=x+1)
    check(w.tile(x,y)==Tile.MOSS && w.tile(x+1,y)==Tile.MOSS)
    val motion=MosskipperMotion()
    fun snap(f:MosskipperMotion.Frame,s:Sighting=b)=check(f.visualX(s,w.clockTicks)==s.x.toDouble())
    fun prime() { motion.observe(w,listOf(a),false); w.tick() }
    prime()
    val live=motion.observe(w,listOf(b),false)
    check(live.visualX(b,w.clockTicks)==a.x.toDouble())
    check(live.gait(b,w.clockTicks)==0.0)
    check(abs(live.gait(b,w.clockTicks+1))>.1)
    check(abs(live.gait(b,w.clockTicks+1))<=1.0)
    check(abs(live.gait(b,w.clockTicks+3,.5))<1e-9)
    check(live.gait(b,w.clockTicks+7)==0.0)
    check(live.visualX(b.copy(species=Species.GLASSBACK),w.clockTicks)==b.x.toDouble())
    check(live.gait(b.copy(species=Species.GLASSBACK),w.clockTicks+1)==0.0)
    check(live.gait(b.copy(ground=y-1),w.clockTicks+1)==0.0)
    check(motion.observe(w,listOf(b),false)===live)
    w.tick(); check(motion.observe(w,listOf(b),false)===live)
    val reduced=motion.observe(w,listOf(b),true)
    snap(reduced)
    check(reduced.gait(b,w.clockTicks+1)==0.0)
    prime(); repeat(2){w.tick()}; snap(motion.observe(w,listOf(b),false))
    prime(); motion.observe(w,emptyList(),false); w.tick(); snap(motion.observe(w,listOf(b),false))
    prime(); val big=b.copy(x=x+2); snap(motion.observe(w,listOf(big),false),big)
    prime(); val higher=b.copy(ground=y-1); snap(motion.observe(w,listOf(higher),false),higher)
    prime()
    val clone=Sandbox.decode(w.encode()); snap(motion.observe(clone,listOf(b),false))
    prime(); check(w.mine(x+1,y)); snap(motion.observe(w,listOf(b),false))
    // Fresh consecutive samples with the same blocked destination still snap.
    prime(); snap(motion.observe(w,listOf(b),false))
    println("MOSSKIPPER_MOTION_PASS: $natural actual adjacent natural slides, blocked/reappearing/epoch/world/reduced-motion snaps")
}
fun checkSparseMosskipperMotion() {
    var calls=0
    var slides=0
    val period=12
    for(seed in listOf(-117L,-8L,0L)) {
        val world=Sandbox.begin(seed)
        val motion=MosskipperMotion(period)
        val cache=WildlifeSnapshotCache()
        fun sample():List<Sighting> { calls++; return cache.read(world) }
        var old=sample()
        motion.observeCached(world,old,cache,false)
        repeat(64) {
            repeat(period){world.tick()}
            val now=sample()
            val frame=motion.observeCached(world,now,cache,false)
            for(s in now) if(frame.visualX(s,world.clockTicks)!=s.x.toDouble()) {
                val prior=old.single { it.id==s.id }
                check(abs(s.x-prior.x)==1 && s.ground==prior.ground && s.species==Species.MOSSKIPPER)
                check(frame.visualX(s,world.clockTicks+7)==s.x.toDouble())
                slides++
            }
            old=now
        }
    }
    check(calls==195 && slides>0)
    val world=Sandbox.begin(-117)
    repeat(40){world.tick()}
    val x=kotlin.math.floor(world.x).toInt()
    val y=checkNotNull(world.firstWildlifeGround(x)).y
    val a=Sighting(1,Species.MOSSKIPPER,x,y,Intent.FORAGE)
    val b=a.copy(x=x+1)
    val motion=MosskipperMotion(period)
    fun exact(gap:Int,clear:Boolean=false):Boolean {
        motion.clear()
        motion.observe(world,listOf(a),false)
        repeat(gap){world.tick()}
        if(clear) motion.clear()
        return motion.observe(world,listOf(b),false).visualX(b,world.clockTicks)==a.x.toDouble()
    }
    check(exact(12) && !exact(11) && !exact(13) && !exact(24) && !exact(12,true))
    val cache=WildlifeSnapshotCache()
    val stale=cache.read(world)
    motion.observeCached(world,stale,cache,false)
    repeat(period){world.tick()}
    val invalid=motion.observeCached(world,stale,cache,false)
    check(stale.all { invalid.visualX(it,world.clockTicks)==it.x.toDouble() })
    val forged=WildlifeSnapshotCache { listOf(b) }
    val fake=forged.read(world)
    val rejected=motion.observeCached(world,fake,forged,false)
    check(rejected.visualX(b,world.clockTicks)==b.x.toDouble())
    println("MOSSKIPPER_SPARSE_PASS: $slides actual slides from $calls natural samples at 12 ticks; short/long/cleared gaps snap")
}
fun main()=checkMosskipperMotion()
