package com.shamelessabyss.vesperwake.core

import kotlin.math.abs
import kotlin.math.floor

enum class EncounterEvent { NONE, TELEGRAPH, STAGGER, DODGE, HIT, EXHAUSTED, RECOVERED, CANCELED, COVERED }
data class StrikeWarning(val enemyId:Long,val x:Double,val y:Double,val release:Long)

/** A short supercover segment in the simulated tile grid; exact endpoint ownership is by floor. */
internal object GlassbackCover {
    private const val MAX_SPAN=5.0
    fun clear(sx:Double,sy:Double,ex:Double,ey:Double,tile:(Int,Int)->Tile):Boolean {
        if(!(sx.isFinite() && sy.isFinite() && ex.isFinite() && ey.isFinite()) ||
            maxOf(abs(sx),abs(sy),abs(ex),abs(ey))>1_000_000) return false
        val dx=ex-sx; val dy=ey-sy
        if(abs(dx)>MAX_SPAN || abs(dy)>MAX_SPAN) return false
        var x=floor(sx).toInt(); var y=floor(sy).toInt()
        val endX=floor(ex).toInt(); val endY=floor(ey).toInt()
        if(tile(x,y)!=Tile.AIR) return false
        val stepX=if(dx>0)1 else if(dx<0)-1 else 0
        val stepY=if(dy>0)1 else if(dy<0)-1 else 0
        val deltaX=if(stepX==0) Double.POSITIVE_INFINITY else abs(1/dx)
        val deltaY=if(stepY==0) Double.POSITIVE_INFINITY else abs(1/dy)
        var tx=if(stepX==0) Double.POSITIVE_INFINITY else
            (if(stepX>0) x+1.0-sx else sx-x)/abs(dx)
        var ty=if(stepY==0) Double.POSITIVE_INFINITY else
            (if(stepY>0) y+1.0-sy else sy-y)/abs(dy)
        repeat(13) {
            val next=minOf(tx,ty)
            if(next>=1.0) return (x==endX && y==endY) || tile(endX,endY)==Tile.AIR
            if(tx.isFinite() && ty.isFinite() && abs(tx-ty)<=1e-10) {
                if(next>0.0 && (tile(x+stepX,y)!=Tile.AIR || tile(x,y+stepY)!=Tile.AIR)) return false
                x+=stepX; y+=stepY; tx+=deltaX; ty+=deltaY
            } else if(tx<ty) { x+=stepX; tx+=deltaX }
            else { y+=stepY; ty+=deltaY }
            if(tile(x,y)!=Tile.AIR) return false
        }
        return false
    }
}

/** Fictional, session-only timed encounter. No saved combat state or inventory loss. */
class GlassbackEncounter {
    companion object {
        const val TELL=42L
        const val GUARD=12L
        const val RADIUS=1.25
        private fun after(t:Long,d:Long)=if(t>Long.MAX_VALUE-d) Long.MAX_VALUE else t+d
    }
    var resolve=3; private set
    var warning:StrikeWarning?=null; private set
    val isExhausted get()=resolve==0
    private var nextTell=0L
    private var recover=0L
    private var previous=-1L
    private var held=false
    private data class Origin(val x:Double,val y:Double)
    private var origin:Origin?=null
    private fun clearTell() { warning=null; origin=null }
    fun restAtCamp(world:Sandbox, tx:Int, ty:Int, animals:List<Sighting>):Boolean {
        val now=world.clockTicks
        if(resolve==3 || !canPauseAtCamp(world,tx,ty,animals)) return false
        resolve=3
        nextTell=after(now,96)
        return true
    }

    /** Quiet observation is also available at full resolve, without changing encounter timers. */
    fun canPauseAtCamp(world:Sandbox,tx:Int,ty:Int,animals:List<Sighting>):Boolean {
        val now=world.clockTicks
        if(isExhausted || warning!=null || now<previous || now<nextTell || !world.canRestAtCamp(tx,ty)) return false
        for(enemy in animals) {
            if(enemy.species!=Species.GLASSBACK) continue
            val dx=world.x-(enemy.x+.5); val dy=world.y-(enemy.ground-.5)
            if(dx*dx+dy*dy<=36.0) return false
        }
        return true
    }
    fun step(t:Long,x:Double,y:Double,animals:List<Sighting>,guard:Boolean=false):EncounterEvent =
        step(t,x,y,animals,guard,null)

    fun step(world:Sandbox,animals:List<Sighting>,guard:Boolean=false):EncounterEvent =
        step(world.clockTicks,world.x,world.y,animals,guard,world)

    private fun step(t:Long,x:Double,y:Double,animals:List<Sighting>,guard:Boolean,world:Sandbox?):EncounterEvent {
        require(t>=0 && x.isFinite() && y.isFinite())
        fun clear(sx:Double,sy:Double)=world==null || GlassbackCover.clear(sx,sy,x,y,world::tile)
        if(t<=previous) return EncounterEvent.NONE
        val gap=previous>=0 && previous!=t-1
        previous=t
        val bash=guard && !held; held=guard
        if(isExhausted) {
            if(t<recover) return EncounterEvent.NONE
            resolve=3; nextTell=after(t,96)
            return EncounterEvent.RECOVERED
        }
        val attack=warning
        if(attack!=null) {
            val a=animals.firstOrNull { it.id==attack.enemyId && it.species==Species.GLASSBACK }
            if(gap || a==null || t>attack.release) {
                clearTell(); nextTell=after(t,45); return EncounterEvent.CANCELED
            }
            val left=attack.release-t
            if(bash && left in 1..GUARD && abs(x-(a.x+.5))<=1.6 && abs(y-(a.ground-.5))<=1.4 &&
                clear(a.x+.5,a.ground-.5)) {
                clearTell(); nextTell=after(t,96); return EncounterEvent.STAGGER
            }
            if(left>0) return EncounterEvent.NONE
            val launch=origin
            clearTell()
            val dx=x-attack.x; val dy=y-attack.y
            if(dx*dx+dy*dy>RADIUS*RADIUS) {
                nextTell=after(t,45); return EncounterEvent.DODGE
            }
            if(launch!=null && !clear(launch.x,launch.y)) {
                nextTell=after(t,45); return EncounterEvent.COVERED
            }
            resolve-=1; nextTell=after(t,96)
            if(resolve>0) return EncounterEvent.HIT
            recover=after(t,180)
            return EncounterEvent.EXHAUSTED
        }
        if(t<nextTell || t>Long.MAX_VALUE-TELL) return EncounterEvent.NONE
        var enemy:Sighting?=null
        for(a in animals) {
            if(a.species!=Species.GLASSBACK || a.intent!=Intent.WARN ||
               abs(x-(a.x+.5))>2.25 || abs(y-(a.ground-.5))>1.5) continue
            if((enemy==null || a.id<enemy.id) && clear(a.x+.5,a.ground-.5)) enemy=a
        }
        if(enemy==null) return EncounterEvent.NONE
        origin=if(world!=null) Origin(enemy.x+.5,enemy.ground-.5) else null
        warning=StrikeWarning(enemy.id,floor(x)+.5,floor(y)+.5,t+TELL)
        return EncounterEvent.TELEGRAPH
    }
}

enum class SurveyStep(val hint:String) {
    EARTH("Aim at nearby earth, then hold Use until you have two handfuls."),
    STONE("Open Craft and choose Press Stone."),
    CRYSTAL("Aim for a violet glint below the ridge, then hold Use on exposed lumen."),
    LIGHT("Select lumen on the hotbar, aim at an empty tile, then press Use."),
    DONE("The light you placed now belongs to this world.")
}
