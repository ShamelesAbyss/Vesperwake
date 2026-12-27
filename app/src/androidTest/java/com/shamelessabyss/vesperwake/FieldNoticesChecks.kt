// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.NightBox
import com.shamelessabyss.vesperwake.core.MineResult
import com.shamelessabyss.vesperwake.core.nightLayout
import com.shamelessabyss.vesperwake.core.overlaps
import java.nio.ByteBuffer
import java.util.UUID

internal object FieldNoticesChecks {
    @JvmStatic fun main(args:Array<String>) {
        verify()
        println("FIELD_NOTICES_OK grouped gains, history, reopens, invalid frames and movable HUD")
    }

    fun verify() {
        val world=UUID(7,8)
        val header=ByteBuffer.allocate(34).putInt(0x56504331).putShort(5).putShort(5)
            .putLong(7).putLong(8).putLong(541).put(2).put('F'.code.toByte()).array()
        check(FieldNotices.worldId(header)==world)
        check(FieldNotices.worldId(header.copyOf(33))==null)
        check(FieldNotices.worldId(header.copyOf().also { it[33]=0 })==null)
        check(FieldNotices.worldId(null)==null)

        val n=FieldNoticesLog()
        n.bind(world,541,23,1,null)
        fun tick(t:Long,count:Int=0,coins:Long=0,hp:Int=70,quiet:Boolean=false,at:Long=t*100,
                 ore:SeamNote?=null)=n.read(t,at,hp,count,count,count,count,count,coins,quiet,ore)
        tick(1,10)
        check(n.history().isEmpty())
        tick(2,11,10)
        tick(3,13,12)
        tick(3,13,12)
        check(n.history()==listOf("+12 Copper coins","+3 Timber","+3 Stone","+3 Lumen","+3 Moss","+3 Earth"))
        tick(4,4,0)
        check(n.history().size==6)
        tick(5,5,0,ore=SeamNote("","",MineResult.MINED,1,2,5,1,1,MinedOre.IRON))
        check(n.visible?.text=="+1 Iron")
        n.event(FieldItem.SHELTER,56,540)
        check(n.visible?.text=="+1 Iron")
        n.event(FieldItem.PICK,23,550)
        n.event(FieldItem.PICK,23,560)
        check(n.history().count { it==FieldItem.PICK.title }==1)
        tick(6,999,20,hp=0)
        n.event(FieldItem.RECIPE,23,610)
        tick(7,22,8589934592)
        check(n.history().size==8 && n.visible==null)
        tick(8,22,8589934593,quiet=true)
        check(n.history().first()=="+1 Copper coins" && n.visible==null)
        tick(9,-1)
        tick(10,23,8589934595)
        check(n.history().first()=="+1 Copper coins" && n.visible==null)
        tick(11,23,8589934596,at=2600)
        check(n.history().take(2)==listOf("+1 Copper coins","+1 Copper coins"))
        val saved=n.encode()
        check(!n.matches(world,541,24,11))
        check(!n.matches(world,541,23,10))
        check(!n.matches(UUID(5,6),541,23,11))
        check(!n.matches(world,43,23,11))
        n.bind(world,541,24,11,saved)
        tick(11,70,111)
        check(n.encode()==saved && n.visible==null && !n.dirty)
        n.bind(world,541,24,5,saved)
        check(n.history().none { it=="+1 Copper coins" })
        n.bind(null,541,25,10,saved)
        check(n.history().isEmpty())
        n.bind(world,541,26,10,"8|PICK|7;9|COINS|-5;7|NOPE|3;corrupt")
        check(n.history().isEmpty())
        for(i in 11..100)tick(i.toLong(),i,at=i*2000L)
        check(n.history().size==FieldNoticesLog.LIMIT)
        check(n.encode().length<2048)
        workshopNotes(world)

        for((w,h) in listOf(320 to 560,360 to 760,740 to 320,440 to 450,720 to 700,1344 to 700))
        for(mirror in listOf(false,true))for(lower in listOf(false,true)) {
            val deck=nightLayout(w,h,1f,lower,mirror,100)
            val box=checkNotNull(deck.noticeSpace(145,38)) { "No room on $w x $h, lower=$lower" }
            check(deck.boxes.none(box::overlaps))
            val portrait=deck.boxes.first()
            check(!box.overlaps(NightBox(portrait.x,portrait.y,portrait.w+176,portrait.h)))
            check(box.y+box.h<=h*2/5 && box.x>=0 && box.x+box.w<=w)
            val moved=deck.copy(boxes=deck.boxes.toMutableList().apply { this[2]=box })
            check(moved.noticeSpace(145,38)?.overlaps(box)!=true)
            check(deck.noticeSpace(w,38)==null)
        }
    }

    private fun workshopNotes(world:UUID) {
        val log=FieldNoticesLog()
        val legacy="1|PICK|0;2|TIMBER|8"
        log.bind(world,541,19,2,legacy)
        check(log.encode()==legacy && log.workshop().isEmpty())
        fun sample(t:Long,stone:Int,note:SeamNote?)=
            log.read(t,100*t,100,0,0,0,stone,8,0,false,note)
        val blocked=SeamNote("Metal","",MineResult.INSUFFICIENT_TOOL,-23,7,3,0,0,
            guide=SeamGuide(MineralTool.KNIFE,-23,7,false))
        sample(2,1,null)
        sample(3,1,blocked)
        sample(4,1,blocked)
        check(log.visible?.text=="Next · Flint Knife" && log.history().size==3)
        check(log.history().first()=="Blocked at -23, 7 · next Flint Knife")
        check(log.workshop().contains("2 flint + 1 stone"))
        val found=SeamNote("","",MineResult.MINED,-31,8,5,0,0,MinedOre.COPPER,
            SeamGuide(MineralTool.PICK,-31,8,true))
        sample(5,1,found)
        check(log.history().size==3) // No extra stone in this publication.
        sample(6,2,found)
        check(log.visible?.text=="Craft Copper Pick")
        check(log.history().take(3)==listOf("Copper Pick ready at -31, 8","+1 Copper ore","+1 Stone"))
        val saved=log.encode()
        val fresh=FieldNoticesLog()
        fresh.bind(world,541,20,7,saved+";3|PICK|0|KNIFE|bad|2;4|TIMBER|8|PICK|1|1")
        check(fresh.history()==log.history() && fresh.visible==null)
        check(fresh.workshop().contains("3 copper ore + 2 stone") && fresh.workshop()==log.workshop())
        fresh.bind(world,541,21,4,saved)
        check(fresh.workshop().contains("Flint Knife") && !fresh.workshop().contains("Copper Pick"))
    }
}
