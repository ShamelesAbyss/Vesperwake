package com.shamelessabyss.vesperwake.core

import kotlin.math.abs
import kotlin.math.floor

enum class Species { MOSSKIPPER, GLASSBACK }
enum class Intent { FORAGE, FLEE, GUARD, WARN }
data class Sighting(val id: Long, val species: Species, val x: Int, val ground: Int, val intent: Intent)

/** Local encounters reconstructed from one world snapshot, independent of order and save history. */
object Wildlife {
    const val MAX = 10
    private fun mix(input: Long): Long {
        var n = (input xor (input ushr 30)) * -4658895280553007687L
        n = (n xor (n ushr 27)) * -7723592293110705685L
        return n xor (n ushr 31)
    }
    private fun ground(w: Sandbox, x: Int, species: Species): Int? {
        for (y in -96..18) {
            val t=w.tile(x,y)
            if(t==Tile.AIR) continue
            if(y < 1) return null
            return when {
                t==Tile.MOSS || (species==Species.GLASSBACK && (t==Tile.EARTH || t==Tile.STONE)) -> y
                else -> null
            }
        }
        return null
    }
    fun nearby(w: Sandbox): List<Sighting> {
        val out=ArrayList<Sighting>(MAX)
        val px=floor(w.x).toInt()
        val region=Math.floorDiv(px,24)
        for(r in region-2..region+2) for(species in Species.entries) {
            if(species==Species.GLASSBACK && (w.dayPhase<.53 || w.dayPhase>=.97)) continue
            val hash=mix(w.seed xor (r.toLong()*-7046029254386353131L) xor (species.ordinal+1).toLong())
            val anchor=r*24+7+Math.floorMod(hash.toInt(),10)
            val origin=ground(w,anchor,species) ?: continue
            val near=abs(w.y-origin)<=3.0 && abs(px-anchor)<=6
            val status=when(species) {
                Species.MOSSKIPPER -> if(near) Intent.FLEE else Intent.FORAGE
                Species.GLASSBACK -> if(near) Intent.WARN else Intent.GUARD
            }
            val dx=when(status) {
                Intent.FLEE -> if(px<=anchor) 5 else -5
                Intent.FORAGE -> Math.floorMod(w.clockTicks/24+Math.floorMod(hash,7L),7L).toInt()-3
                Intent.WARN -> (px-anchor).coerceIn(-3,3)
                Intent.GUARD -> 0
            }
            var x=anchor; var floor=origin
            val direction=dx.compareTo(0)
            repeatReach@ for(i in 1..abs(dx)) {
                val next=ground(w,x+direction,species) ?: break@repeatReach
                if(abs(next-floor)>1) break@repeatReach
                x+=direction; floor=next
            }
            out.add(Sighting(r.toLong()*2+species.ordinal,species,x,floor,status))
        }
        return out
    }
}

data class ListeningReach(val x: Int, val y: Int, val lightX: Int, val lightY: Int)
/** Find a real ledge with headroom below a roof and trace its nearby source of lumen. */
fun Sandbox.listeningReach(cx: Int, cy: Int): ListeningReach? {
    if(cx !in -999_980..999_980 || cy !in -80..112) return null
    for(r in 0..8) for(dy in -r..r) for(dx in -r..r) {
        if(abs(dx)+abs(dy)!=r) continue
        val x=cx+dx; val y=cy+dy
        if(tile(x,y)!=Tile.AIR || tile(x+1,y)!=Tile.AIR || tile(x,y-1)==Tile.AIR ||
           tile(x+1,y-1)==Tile.AIR || tile(x,y+1)==Tile.AIR || tile(x+1,y+1)==Tile.AIR) continue
        for(lr in 1..4) for(ly in -lr..lr) for(lx in -lr..lr) {
            if(abs(lx)+abs(ly)==lr && tile(x+lx,y+ly)==Tile.LUMEN)
                return ListeningReach(x,y,x+lx,y+ly)
        }
    }
    return null
}
