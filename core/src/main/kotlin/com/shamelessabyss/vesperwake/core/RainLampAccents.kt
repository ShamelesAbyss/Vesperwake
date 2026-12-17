package com.shamelessabyss.vesperwake.core

/** Bounded cosmetic evidence: player-installed light, actual column rain, and open vertical sky. */
object RainLampAccents {
    const val MAX_CANDIDATES=12
    const val MAX_ACCENTS=4
    const val MAX_SKY_PROBES=448
    private const val SKY=-96
    data class Cell(val x:Int,val y:Int)
    fun sample(world:Sandbox,candidates:List<Cell>,cosmeticsEnabled:Boolean=true):List<Cell> =
        inspect(candidates,cosmeticsEnabled,world::isPlacedLumen,world::weatherAt,world::tile)
    internal fun inspect(candidates:List<Cell>,cosmeticsEnabled:Boolean,
                         installed:(Int,Int)->Boolean,weather:(Int)->Weather,tile:(Int,Int)->Tile):List<Cell> {
        if(!cosmeticsEnabled || candidates.isEmpty()) return emptyList()
        val result=ArrayList<Cell>(MAX_ACCENTS)
        var probes=0
        for(i in 0 until minOf(candidates.size,MAX_CANDIDATES)) {
            val lamp=candidates[i]
            if(lamp.x !in -999_999..999_999 || lamp.y !in SKY..127 || lamp in result) continue
            if(!installed(lamp.x,lamp.y) || weather(lamp.x)!=Weather.RAIN) continue
            var skyConfirmed=true
            for(y in lamp.y-1 downTo SKY) {
                if(probes>=MAX_SKY_PROBES) { skyConfirmed=false; break }
                probes++
                if(tile(lamp.x,y)!=Tile.AIR) { skyConfirmed=false; break }
            }
            if(skyConfirmed) {
                result.add(lamp)
                if(result.size==MAX_ACCENTS) break
            }
        }
        return result
    }
}
