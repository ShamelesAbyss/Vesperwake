// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.util.UUID

internal enum class FieldItem(val title:String,val cue:Boolean=false) {
    EARTH("Earth"), MOSS("Moss"), LUMEN("Lumen"), STONE("Stone"), TIMBER("Timber"),
    COINS("Copper coins"), FLINT("Flint"), COPPER("Copper ore"), IRON("Iron"),
    PICK("Stronger pick needed",true), FULL("Stack full",true), SHELTER("Shelter complete",true), RECIPE("New recipe",true)
}

/** A short local account of what the player saw, never a second inventory.
 * Only the immutable counts of a presented snapshot are compared. No starting
 * balance, active timer, event identifier or command survives a session. */
internal class FieldNoticesLog {
    class Line(val item:FieldItem,val count:Long,val tick:Long,val time:Long) {
        val text=if(count==0L)item.title else "+$count ${item.title}"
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
    val key get()=world
    var visible:Line?=null
        private set
    var dirty=false
        private set
    fun markSaved() { dirty=false }
    fun history()=lines.map { it.text }
    fun matches(id:UUID?,seed:Long,sid:Long,tick:Long)=session==sid && world==id && this.seed==seed && tick>=this.tick

    fun bind(id:UUID?,seed:Long,sid:Long,tick:Long,stored:String?) {
        lines.clear()
        world=id
        this.seed=seed
        session=sid
        this.tick=tick
        dirty=false
        suspendReading()
        if(id==null || stored.isNullOrEmpty() || stored.length>2048)return
        // Ignore events from beyond a rolled-back save. Stored entries are
        // Journal-only; zero HUD animations and no speech on first read.
        for(row in stored.split(';').take(LIMIT)) {
            val p=row.split('|')
            if(p.size!=3)continue
            val at=p[0].toLongOrNull()?.takeIf { it in 0..tick } ?: continue
            val kind=FieldItem.entries.firstOrNull { it.name==p[1] } ?: continue
            val value=p[2].toLongOrNull() ?: continue
            if(if(kind.cue)value!=0L else value<=0L)continue
            lines.add(Line(kind,value,at,-1))
        }
    }

    fun encode()=lines.joinToString(";") { "${it.tick}|${it.item.name}|${it.count}" }

    fun suspendReading() {
        ready=false
        balance=null
        visible=null
    }

    // Invalid, fallen or interrupted frames break the chain. A respawn or a
    // first valid inventory is a baseline, even if the native session is reused.
    fun read(at:Long,now:Long,hp:Int,earth:Int,moss:Int,lumen:Int,stone:Int,wood:Int,coins:Long,
             quiet:Boolean,signal:FieldItem?=null) {
        if(session<=0 || at<tick || hp !in 1..100 || earth !in 0..8192 || moss !in 0..8192 ||
            lumen !in 0..8192 || stone !in 0..8192 || wood !in 0..999 || coins !in 0..MAX_COPPER) {
            suspendReading()
            return
        }
        tick=at
        this.quiet=quiet
        if(quiet)visible=null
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
            if(lumen>last.lumen)add(FieldItem.LUMEN,lumen-last.lumen.toLong(),now)
            if(stone>last.stone)add(FieldItem.STONE,stone-last.stone.toLong(),now)
            if(wood>last.wood)add(FieldItem.TIMBER,wood-last.wood.toLong(),now)
            if(coins>last.coins)add(FieldItem.COINS,coins-last.coins,now)
        }
        if(signal!=null)when(signal) {
            FieldItem.FLINT,FieldItem.COPPER,FieldItem.IRON -> if(stone>last.stone)add(signal,1,now)
            else -> event(signal,session,now)
        }
    }

    fun event(kind:FieldItem,sid:Long,now:Long) {
        if(ready && session==sid && kind.cue)add(kind,0,now)
    }

    private fun add(item:FieldItem,amount:Long,now:Long) {
        val i=lines.indexOfFirst { it.item==item }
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
        val line=Line(item,count,tick,now)
        lines.add(0,line)
        if(!quiet)visible=line
        dirty=true
    }

    companion object {
        const val LIMIT=18
        const val MAX_COPPER=2147483647999999L
    }
}
