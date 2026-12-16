package com.shamelessabyss.vesperwake.core

import kotlin.math.abs
import kotlin.math.floor

enum class EncounterEvent { NONE, TELEGRAPH, STAGGER, DODGE, HIT, EXHAUSTED, RECOVERED, CANCELED }
data class StrikeWarning(val enemyId:Long,val x:Double,val y:Double,val release:Long)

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
    fun restAtCamp(world:Sandbox, tx:Int, ty:Int, animals:List<Sighting>):Boolean {
        val now=world.clockTicks
        if(resolve==3 || isExhausted || warning!=null || now<previous || now<nextTell || !world.canRestAtCamp(tx,ty)) return false
        for(enemy in animals) {
            if(enemy.species!=Species.GLASSBACK) continue
            val dx=world.x-(enemy.x+.5); val dy=world.y-(enemy.ground-.5)
            if(dx*dx+dy*dy<=36.0) return false
        }
        resolve=3
        nextTell=after(now,96)
        return true
    }
    fun step(t:Long,x:Double,y:Double,animals:List<Sighting>,guard:Boolean=false):EncounterEvent {
        require(t>=0 && x.isFinite() && y.isFinite())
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
                warning=null; nextTell=after(t,45); return EncounterEvent.CANCELED
            }
            val left=attack.release-t
            if(bash && left in 1..GUARD && abs(x-(a.x+.5))<=1.6 && abs(y-(a.ground-.5))<=1.4) {
                warning=null; nextTell=after(t,96); return EncounterEvent.STAGGER
            }
            if(left>0) return EncounterEvent.NONE
            warning=null
            val dx=x-attack.x; val dy=y-attack.y
            if(dx*dx+dy*dy>RADIUS*RADIUS) {
                nextTell=after(t,45); return EncounterEvent.DODGE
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
            if(enemy==null || a.id<enemy.id) enemy=a
        }
        if(enemy==null) return EncounterEvent.NONE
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
class SurveyGuide(earth:Int,stone:Int,lumen:Int) {
    var step=when { stone>0 && lumen>0->SurveyStep.LIGHT; stone>0->SurveyStep.CRYSTAL; earth>=2->SurveyStep.STONE; else->SurveyStep.EARTH }
        private set
    fun mined(tile:Tile,count:Int) {
        if(step==SurveyStep.EARTH && tile==Tile.EARTH && count>=2) step=SurveyStep.STONE
        if(step==SurveyStep.CRYSTAL && tile==Tile.LUMEN && count>0) step=SurveyStep.LIGHT
    }
    fun crafted(recipe:Recipe,lumen:Int) {
        if(step==SurveyStep.STONE && recipe==Recipe.PRESS_STONE) step=if(lumen>0) SurveyStep.LIGHT else SurveyStep.CRYSTAL
    }
    fun placed(tile:Tile) { if(step==SurveyStep.LIGHT && tile==Tile.LUMEN) step=SurveyStep.DONE }
}

