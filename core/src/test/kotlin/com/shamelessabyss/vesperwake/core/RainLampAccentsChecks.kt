package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32

fun checkRainLampAccents() {
    fun c(x:Int,y:Int)=RainLampAccents.Cell(x,y)
    val candidates=listOf(c(0,1),c(1,1),c(2,1),c(3,1),c(4,-96))
    val accent=RainLampAccents.inspect(candidates,true,{x,_->x!=0},
        {x->if(x==1) Weather.CLEAR else Weather.RAIN},
        {x,y->if(x==2 && y==-70) Tile.STONE else Tile.AIR})
    check(accent==listOf(c(3,1),c(4,-96)))
    check(RainLampAccents.inspect(candidates,false,{_,_->error("disabled")},{error("disabled")},{_,_->error("disabled")}).isEmpty())
    var dryChecks=0
    check(RainLampAccents.inspect(List(30){c(it,0)},true,{_,_->dryChecks++;false},{error("no lamp")},{_,_->error("no lamp")}).isEmpty())
    check(dryChecks==RainLampAccents.MAX_CANDIDATES)
    var probes=0
    val tall=RainLampAccents.inspect(List(12){c(it,127)},true,{_,_->true},{Weather.RAIN},{_,_->probes++;Tile.AIR})
    check(tall==listOf(c(0,127),c(1,127)) && probes==RainLampAccents.MAX_SKY_PROBES)
    check(RainLampAccents.inspect(List(12){c(it,-96)},true,{_,_->true},{Weather.RAIN},{_,_->error("above editable sky")}).size==
        RainLampAccents.MAX_ACCENTS)
    fun decoded(bytes:ByteArray,episode:Long):Sandbox {
        val copy=bytes.copyOf(); val b=ByteBuffer.wrap(copy)
        b.putLong(copy.size-13,episode*Sandbox.WEATHER_TICKS)
        b.putInt(copy.size-4,CRC32().apply{update(copy,0,copy.size-4)}.value.toInt())
        return Sandbox.decode(copy)
    }
    val fresh=Sandbox.begin(8).encode()
    ByteBuffer.wrap(fresh).putDouble(16,95.5).putDouble(24,-16.0).putInt(49,1).putInt(53,1)
    val wet=(0L..63L).first{e->decoded(fresh,e).let{it.weatherAt(95)==Weather.CLEAR && it.weatherAt(96)==Weather.RAIN}}
    val dry=(0L..63L).first{e->decoded(fresh,e).let{it.weatherAt(95)==Weather.RAIN && it.weatherAt(96)==Weather.CLEAR}}
    val lamp=c(96,-16)
    val live=decoded(fresh,wet)
    check(live.place(lamp.x,lamp.y,Tile.LUMEN) && live.isPlacedLumen(lamp.x,lamp.y))
    val placed=live.encode(); val clock=live.clockTicks; val epoch=live.terrainEpoch
    check(RainLampAccents.sample(live,listOf(lamp))==listOf(lamp))
    check(live.encode().contentEquals(placed) && live.clockTicks==clock && live.terrainEpoch==epoch)
    check(RainLampAccents.sample(decoded(placed,dry),listOf(lamp)).isEmpty())
    check(live.place(lamp.x,lamp.y-2,Tile.STONE))
    val roof=live.encode()
    check(RainLampAccents.sample(live,listOf(lamp)).isEmpty() && live.encode().contentEquals(roof))
    val natural=Sandbox.begin(8)
    check(natural.tile(0,15)==Tile.LUMEN && !natural.isPlacedLumen(0,15))
    check(RainLampAccents.sample(natural,listOf(c(0,15))).isEmpty())
    println("Rain lamps: local opposing weather, true sky vs roof, natural exclusion, strict caps, byte/tick/epoch neutral")
}
