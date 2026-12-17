package com.shamelessabyss.vesperwake.core

import kotlin.math.abs
import kotlin.math.floor

fun checkVitrialRoad() {
    val natural=Sandbox.begin(-8L)
    var jump=false
    var approach=0
    while(abs(natural.x-95.5)>.000001 && approach++<1500) {
        val prev=natural.x
        natural.tick(Input(jump=jump,moveAxis=((95.5-prev)/.11).coerceIn(-1.0,1.0)))
        jump=!jump && abs(natural.x-prev)<1e-8
    }
    repeat(25){natural.tick()}
    check(natural.clockTicks==895L && natural.x==95.5 && natural.terrainEpoch==0L)
    val arrival=natural.encode()
    class Walk(w:Sandbox) {
        var world=w
        val clock=ShelterScoreStability()
        val road=VitrialRoad()
        var earned=0
        fun col()=floor(world.x).toInt()
        fun cue()=Moonwake.atColumn(world.dayPhase,world.weatherAt(col()),col())
        fun observe():Pair<Moonwake,Moonwake>{
            val next=cue()
            val admitted=clock.observe(world.clockTicks,next)
            val bytes=world.encode()
            if(road.observe(world,next,admitted))earned++
            val phase=road.phase
            check(!road.observe(world,Moonwake.RAIN,Moonwake.RAIN) && road.phase==phase)
            check(!road.observe(world,next,admitted) && world.encode().contentEquals(bytes))
            return next to admitted
        }
        fun tick(input:Input=Input()):Pair<Moonwake,Moonwake>{world.tick(input);return observe()}
        fun waitUntil(at:Long){while(world.clockTicks<at)tick()}
        fun cross(direction:Int,destination:Int,before:Moonwake,after:Moonwake) {
            var steps=0; var onNew=0
            while(steps++<42 && onNew<24) {
                val (proposal,admitted)=tick(if(onNew<5) Input(move=direction) else Input())
                if(col()==destination){
                    onNew++
                    check(proposal==after && admitted==if(onNew<24) before else after)
                    if(onNew<24)check(road.page==null)
                }
            }
            check(onNew==24)
        }
    }
    val good=Walk(Sandbox.decode(arrival))
    good.waitUntil(9000)
    check(good.road.phase==VitrialRoad.Phase.SEEK_STEPPE && good.road.page==null)
    good.cross(1,96,Moonwake.CLEAR_NIGHT,Moonwake.VITRIAL_HUSH)
    check(good.road.phase==VitrialRoad.Phase.RETURN_TO_FEN && good.road.page==null)
    val outbound=good.world.encode()
    good.cross(-1,95,Moonwake.VITRIAL_HUSH,Moonwake.CLEAR_NIGHT)
    check(good.earned==1 && good.road.page?.title=="Vitrial Road" && good.world.clockTicks==9056L)
    val final=good.world.encode()
    repeat(8){good.observe()}
    check(good.earned==1 && good.world.encode().contentEquals(final))
    repeat(8){good.tick()}
    check(good.earned==1 && good.road.page?.title=="Vitrial Road")
    good.world=Sandbox.decode(final)
    good.observe()
    check(good.road.page==null && good.earned==1)
    check(VitrialRoad().page==null && natural.encode().contentEquals(arrival))

    val replaced=Walk(Sandbox.decode(arrival))
    replaced.waitUntil(9000)
    replaced.cross(1,96,Moonwake.CLEAR_NIGHT,Moonwake.VITRIAL_HUSH)
    check(replaced.road.phase==VitrialRoad.Phase.RETURN_TO_FEN)
    replaced.world=Sandbox.decode(outbound)
    replaced.observe()
    check(replaced.road.phase==VitrialRoad.Phase.SEEK_FEN && replaced.road.page==null)
    replaced.cross(-1,95,Moonwake.VITRIAL_HUSH,Moonwake.CLEAR_NIGHT)
    check(replaced.earned==0 && replaced.road.phase==VitrialRoad.Phase.SEEK_STEPPE)

    val day=Walk(Sandbox.decode(arrival))
    day.waitUntil(9000)
    day.cross(1,96,Moonwake.CLEAR_NIGHT,Moonwake.VITRIAL_HUSH)
    check(day.road.phase==VitrialRoad.Phase.RETURN_TO_FEN)
    day.waitUntil(13392)
    check(day.world.weatherAt(96)==Weather.CLEAR && day.cue()==Moonwake.QUIET)
    check(day.road.phase==VitrialRoad.Phase.SEEK_FEN && day.road.page==null)

    val rain=Walk(Sandbox.decode(arrival))
    rain.waitUntil(37768)
    check(rain.cue()==Moonwake.CLEAR_NIGHT && rain.road.phase==VitrialRoad.Phase.SEEK_STEPPE)
    rain.cross(1,96,Moonwake.CLEAR_NIGHT,Moonwake.VITRIAL_HUSH)
    check(rain.road.phase==VitrialRoad.Phase.RETURN_TO_FEN)
    rain.waitUntil(37800)
    check(rain.world.weatherAt(96)==Weather.RAIN && rain.cue()==Moonwake.RAIN)
    check(rain.road.phase==VitrialRoad.Phase.SEEK_FEN && rain.road.page==null)

    val gap=Walk(Sandbox.decode(arrival))
    gap.waitUntil(9000)
    gap.cross(1,96,Moonwake.CLEAR_NIGHT,Moonwake.VITRIAL_HUSH)
    check(gap.road.phase==VitrialRoad.Phase.RETURN_TO_FEN)
    repeat(2){gap.world.tick()} // missed completed observations, not an advanced time fixture
    gap.observe()
    check(gap.road.phase==VitrialRoad.Phase.SEEK_FEN && gap.road.page==null)
    check(listOf(good,replaced,day,rain,gap).all{it.world.terrainEpoch==0L})
    println("VITRIAL_ROAD_PASS: seed -8 clear night out and back, once at tick 9056; natural rain/day, missed tick, and replacement reset")
}

