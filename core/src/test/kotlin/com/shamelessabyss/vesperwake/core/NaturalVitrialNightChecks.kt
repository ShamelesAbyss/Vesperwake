package com.shamelessabyss.vesperwake.core

import kotlin.math.abs
import kotlin.math.floor

/** Real surface approach and clear-night biome handoffs, not audio playback. */
fun checkNaturalVitrialNightHandoff() {
    val world=Sandbox.begin(FieldRoutePreset.VITRIAL_ROAD.seed)
    val gate=ShelterScoreStability()
    fun col()=floor(world.x).toInt()
    fun cue()=Moonwake.atColumn(world.dayPhase,world.weatherAt(col()),col())
    fun advance(input:Input=Input()):Pair<Moonwake,Moonwake> {
        world.tick(input)
        val proposed=cue()
        return proposed to gate.observe(world.clockTicks,proposed)
    }
    check(world.clockTicks==0L && world.x==4.5)
    var jump=false
    var approach=0
    while(abs(world.x-95.5)>.000001 && approach++<1500){
        val previous=world.x
        advance(Input(jump=jump, moveAxis=((95.5-previous)/.11).coerceIn(-1.0,1.0)))
        jump=!jump && abs(world.x-previous)<1e-8
    }
    repeat(25){advance()}
    check(col()==95 && abs(world.x-95.5)<.000001)
    check(RegionClimate.at(95)==Biome.LANTERNFEN && RegionClimate.at(96)==Biome.VITRIAL_STEPPE)
    val approachTick=world.clockTicks
    val limit=world.clockTicks+3*Sandbox.DAY_TICKS
    fun clearRoom():Boolean {
        val dayTick=world.clockTicks%Sandbox.DAY_TICKS
        val weatherTick=world.clockTicks%Sandbox.WEATHER_TICKS
        return dayTick in 7920L..13290L && weatherTick<=Sandbox.WEATHER_TICKS-100L &&
            world.weatherAt(95)==Weather.CLEAR && world.weatherAt(96)==Weather.CLEAR
    }
    while(!clearRoom() && world.clockTicks<limit)advance()
    check(clearRoom() && cue()==Moonwake.CLEAR_NIGHT && gate.admitted==Moonwake.CLEAR_NIGHT)
    check(Moonwake.from(world.dayPhase,Weather.CLEAR)==Moonwake.CLEAR_NIGHT)
    val clearTick=world.clockTicks
    val episode=clearTick/Sandbox.WEATHER_TICKS
    fun cross(direction:Int,destination:Int,initial:Moonwake,next:Moonwake):Pair<Long,Long> {
        var move=0
        var newTicks=0
        var crossed=-1L
        while(newTicks<24 && move++<42) {
            val input=if(newTicks<5)Input(move=direction) else Input()
            val (proposal,admitted)=advance(input)
            check(world.weatherAt(95)==Weather.CLEAR && world.weatherAt(96)==Weather.CLEAR &&
                world.clockTicks/Sandbox.WEATHER_TICKS==episode)
            if(col()!=destination) {
                check(crossed==-1L && proposal==initial && admitted==initial)
                continue
            }
            if(crossed<0)crossed=world.clockTicks
            newTicks++
            check(proposal==next && admitted==if(newTicks<24)initial else next)
        }
        check(newTicks==24)
        check(world.clockTicks==crossed+23L)
        return crossed to world.clockTicks
    }
    val east=cross(1,96,Moonwake.CLEAR_NIGHT,Moonwake.VITRIAL_HUSH)
    val west=cross(-1,95,Moonwake.VITRIAL_HUSH,Moonwake.CLEAR_NIGHT)
    val before=world.encode()
    val still=gate.observe(world.clockTicks,cue())
    check(still==Moonwake.CLEAR_NIGHT && world.encode().contentEquals(before))
    val reopened=Sandbox.decode(before)
    check(reopened.encode().contentEquals(before) && reopened.weatherAt(95)==Weather.CLEAR)
    check(world.terrainEpoch==0L && listOf(Tile.EARTH,Tile.MOSS,Tile.STONE,Tile.LUMEN).all{world.count(it)==0})
    println("VITRIAL_SEAM_NATURAL_PASS: seed=-8 approach=$approachTick clear=$clearTick east=$east west=$west terrain=unedited")
}

