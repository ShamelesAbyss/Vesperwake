// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.MineResult
import com.shamelessabyss.vesperwake.core.Tile
import java.util.UUID

internal enum class FieldItem(val title:String,val cue:Boolean=false) {
    EARTH("Earth"), MOSS("Moss"), LUMEN("Lumen"), STONE("Stone"), TIMBER("Timber"),
    COINS("Copper coins"), FLINT("Flint"), COPPER("Copper ore"), IRON("Iron"),
    PICK("Stronger pick needed",true), FULL("Stack full",true), SHELTER("Shelter complete",true), RECIPE("New recipe",true)
}

/** Tool choices share the painted slot, never the journal or its save codec. */
internal interface FieldLabel {
    val item:FieldItem
    val text:String
    val time:Long
    val count:Long
}

internal class ToolLabel private constructor(override val item:FieldItem,override val time:Long):FieldLabel {
    override val count=0L
    override val text=if(item==FieldItem.PICK)"Mine" else "Build · ${item.title}"

    companion object {
        fun pick(tile:Tile,at:Long):ToolLabel? {
            val item=when(tile) {
                Tile.AIR -> FieldItem.PICK
                Tile.EARTH -> FieldItem.EARTH
                Tile.MOSS -> FieldItem.MOSS
                Tile.LUMEN -> FieldItem.LUMEN
                Tile.STONE -> FieldItem.STONE
                Tile.BEDROCK -> return null
            }
            return ToolLabel(item,at)
        }
    }
}

/** A short local account of what the player saw, never a second inventory.
 * Only the immutable counts of a presented snapshot are compared. No starting
 * balance, active timer, event identifier or command survives a session. */
internal class FieldNoticesLog {
    class Line(override val item:FieldItem,override val count:Long,val tick:Long,
               override val time:Long,val guide:SeamGuide?=null):FieldLabel {
        override val text=when {
            guide!=null -> (if(guide.ready)"Craft " else "Next · ")+guide.tool.title
            count==0L -> item.title
            else -> "+$count ${item.title}"
        }

        // Describe the observation in past tense: ingredients may have been
        // spent after mining, or a different hero may have inherited the map.
        fun entry():String {
            val step=guide ?: return text
            // A first refusal cannot distinguish a copper seam from iron.
            // Show the next upgrade without promising it will be sufficient.
            return if(step.ready)"${step.tool.title} ready at ${step.x}, ${step.y}"
            else "Blocked at ${step.x}, ${step.y} · next ${step.tool.title}"
        }
    }

    private class Balance(val earth:Int,val moss:Int,val lumen:Int,val stone:Int,val wood:Int,val coins:Long)
    private val lines=ArrayList<Line>(LIMIT)
    private var balance:Balance?=null
    private var world:UUID?=null
    private var seed=0L
    private var session=0L
    private var tick=0L
    private var since=0L
    private var quiet=false
    private var ready=false
    private var lastCatch=0L
    val key get()=world
    var visible:Line?=null
        private set
    private var choice:ToolLabel?=null
    val label:FieldLabel? get()=choice ?: visible

    fun select(tile:Tile,now:Long) {
        if(!ready || quiet || now<0)return
        val next=ToolLabel.pick(tile,now) ?: return
        // Never obscure a fresh discovery, failed tool check or recipe.
        // There is no delayed queue of obsolete taps.
        if(visible?.let { now-it.time<1000L }==true)return
        choice=next
    }

    fun clearChoice() { choice=null }

    var dirty=false
        private set
    fun markSaved() { dirty=false }
    fun history()=lines.map { it.entry() }
    fun workshop():String {
        val steps=lines.mapNotNull { it.guide?.tool }.distinct()
        if(steps.isEmpty())return ""
        return steps.joinToString("\n",prefix="Workshop · Mineral tools\n",postfix="\n\n") {
            val material=if(it==MineralTool.PICK)"copper ore" else it.ingredient.lowercase()
            "${it.title} · ${it.cost} $material + ${it.stone} stone. ${it.unlock}."
        }
    }
    fun matches(id:UUID?,seed:Long,sid:Long,tick:Long)=session==sid && world==id && this.seed==seed && tick>=this.tick

    fun bind(id:UUID?,seed:Long,sid:Long,tick:Long,stored:String?) {
        lines.clear()
        world=id
        this.seed=seed
        session=sid
        lastCatch=0L
        this.tick=tick
        dirty=false
        suspendReading()
        if(id==null || stored.isNullOrEmpty() || stored.length>2048)return
        // Ignore events from beyond a rolled-back save. Stored entries are
        // Journal-only; zero HUD animations and no speech on first read.
        for(row in stored.split(';').take(LIMIT)) {
            val p=row.split('|')
            if(p.size!=3 && p.size!=6)continue
            val at=p[0].toLongOrNull()?.takeIf { it in 0..tick } ?: continue
            val kind=FieldItem.entries.firstOrNull { it.name==p[1] } ?: continue
            val value=p[2].toLongOrNull() ?: continue
            if(if(kind.cue)value!=0L else value<=0L)continue
            val guide=if(p.size==3)null else {
                if(kind!=FieldItem.PICK && kind!=FieldItem.RECIPE)continue
                val tool=MineralTool.entries.firstOrNull { it.name==p[3] } ?: continue
                SeamGuide(tool,p[4].toIntOrNull() ?: continue,p[5].toIntOrNull() ?: continue,kind==FieldItem.RECIPE)
            }
            lines.add(Line(kind,value,at,-1,guide))
        }
    }

    fun encode()=lines.joinToString(";") { line ->
        val detail=line.guide?.let { "|${it.tool.name}|${it.x}|${it.y}" }.orEmpty()
        "${line.tick}|${line.item.name}|${line.count}$detail"
    }

    fun suspendReading() {
        choice=null
        ready=false
        balance=null
        visible=null
    }

    // Invalid, fallen or interrupted frames break the chain. A respawn or a
    // first valid inventory is a baseline, even if the native session is reused.
    fun read(at:Long,now:Long,hp:Int,earth:Int,moss:Int,lumen:Int,stone:Int,wood:Int,coins:Long,
             quiet:Boolean,seam:SeamNote?=null,catchUntil:Long=0L,shownCatch:Boolean=false) {
        if(session<=0 || at<tick || hp !in 1..100 || earth !in 0..8192 || moss !in 0..8192 ||
            lumen !in 0..8192 || stone !in 0..8192 || wood !in 0..999 || coins !in 0..MAX_COPPER) {
            suspendReading()
            return
        }
        tick=at
        // Consume the receipt only on its first inventory sample. A covered
        // caption still gets a normal pickup, and mining another Lumen
        // during those same 120 ticks must never be silenced.
        val caught=shownCatch && catchUntil>at && catchUntil!=lastCatch
        if(catchUntil>at)lastCatch=catchUntil
        this.quiet=quiet
        if(quiet) { visible=null; choice=null }
        val last=balance
        val changed=last==null || earth!=last.earth || moss!=last.moss || lumen!=last.lumen ||
            stone!=last.stone || wood!=last.wood || coins!=last.coins
        if(changed)balance=Balance(earth,moss,lumen,stone,wood,coins)
        ready=true
        if(last==null) {
            since=now
            return
        }
        if(changed) {
            if(earth>last.earth)add(FieldItem.EARTH,earth-last.earth.toLong(),now)
            if(moss>last.moss)add(FieldItem.MOSS,moss-last.moss.toLong(),now)
            if(lumen>last.lumen)add(FieldItem.LUMEN,lumen-last.lumen.toLong(),now,
                captioned=caught && lumen==last.lumen+1)
            if(stone>last.stone)add(FieldItem.STONE,stone-last.stone.toLong(),now)
            if(wood>last.wood)add(FieldItem.TIMBER,wood-last.wood.toLong(),now)
            if(coins>last.coins)add(FieldItem.COINS,coins-last.coins,now)
        }
        if(seam==null)return
        val guide=seam.guide
        when(seam.result) {
            // Siltbell is an earth seal, so the wash has no stone delta.
            MineResult.MINED -> if(stone>last.stone ||
                (seam.ore==MinedOre.FLINT && seam.amount==2 && earth>last.earth)) {
                val item=when(seam.ore) {
                    MinedOre.FLINT -> FieldItem.FLINT
                    MinedOre.COPPER -> FieldItem.COPPER
                    MinedOre.IRON -> FieldItem.IRON
                    null -> return
                }
                if(seam.amount !in 1..2 || (seam.amount==2 && item==FieldItem.COPPER))return
                add(item,seam.amount.toLong(),now)
                if(guide?.ready==true)add(FieldItem.RECIPE,0,now,guide)
            }
            MineResult.INSUFFICIENT_TOOL ->
                add(if(guide?.ready==true)FieldItem.RECIPE else FieldItem.PICK,0,now,guide)
            MineResult.STOCK_LIMIT -> add(FieldItem.FULL,0,now)
            else -> Unit
        }
    }

    fun event(kind:FieldItem,sid:Long,now:Long) {
        if(ready && session==sid && kind.cue)add(kind,0,now)
    }

    private fun add(item:FieldItem,amount:Long,now:Long,guide:SeamGuide?=null,captioned:Boolean=false) {
        val i=lines.indexOfFirst { it.item==item && it.guide?.tool==guide?.tool }
        val prev=lines.getOrNull(i)
        var count=amount
        if(prev!=null && prev.time>=since) {
            val elapsed=now-prev.time
            if(amount==0L && elapsed in 0..6000L)return
            if(amount>0 && elapsed in 0..1350L && prev.count<=Long.MAX_VALUE-amount) {
                count+=prev.count
                lines.removeAt(i)
            }
        }
        if(lines.size==LIMIT)lines.removeAt(lines.lastIndex)
        val line=Line(item,count,tick,now,guide)
        lines.add(0,line)
        if(!quiet && !captioned) { choice=null; visible=line }
        dirty=true
    }

    companion object {
        const val LIMIT=18
        const val MAX_COPPER=2147483647999999L
    }
}
