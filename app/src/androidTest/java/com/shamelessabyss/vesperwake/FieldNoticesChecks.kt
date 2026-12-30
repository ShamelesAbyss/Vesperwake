// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.NightBox
import com.shamelessabyss.vesperwake.core.MineResult
import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.core.adjusted
import com.shamelessabyss.vesperwake.core.nightLayout
import com.shamelessabyss.vesperwake.core.overlaps
import java.nio.ByteBuffer
import java.util.UUID

internal object FieldNoticesChecks {
    @JvmStatic fun main(args:Array<String>) {
        verify()
        println("FIELD_NOTICES_OK grouped gains, history, reopens, invalid frames and movable HUD")
    }

    private fun toolChanges() {
        val log=FieldNoticesLog()
        val id=UUID(7,8)
        log.bind(id,541,23,1,null)
        log.select(Tile.AIR,1)
        check(log.label==null)
        fun frame(t:Long,earth:Int=1,quiet:Boolean=false,hp:Int=70) =
            log.read(t,t*100,hp,earth,2,3,4,5,6L,quiet)
        frame(1)
        for((tile,caption) in listOf(Tile.EARTH to "Build · Earth",Tile.MOSS to "Build · Moss",
            Tile.STONE to "Build · Stone",Tile.LUMEN to "Build · Lumen",Tile.AIR to "Mine")) {
            log.select(tile,120)
            check(log.label is ToolLabel && log.label?.text==caption && log.label?.count==0L)
            check(log.visible==null && log.history().isEmpty() && !log.dirty)
        }
        log.select(Tile.BEDROCK,130)
        check(log.label?.text=="Mine" && log.encode().isEmpty())
        frame(2,2)
        val found=checkNotNull(log.visible)
        check(found===log.label && found.text=="+1 Earth")
        log.select(Tile.AIR,1199)
        check(log.label===found)
        log.select(Tile.LUMEN,1200)
        check(log.label?.text=="Build · Lumen" && log.history()==listOf("+1 Earth"))
        frame(13,2,quiet=true)
        log.select(Tile.AIR,1301)
        check(log.label==null)
        frame(14,2)
        log.select(Tile.LUMEN,1401)
        log.clearChoice()
        check(log.label==null)
        log.select(Tile.MOSS,1410)
        frame(15,hp=0)
        check(log.label==null)
        frame(16)
        log.select(Tile.STONE,1601)
        val saved=log.encode()
        log.bind(id,541,24,16,saved)
        check(log.label==null && log.history()==listOf("+1 Earth") && log.encode()==saved)
    }

    private fun landedCatch() {
        val log=FieldNoticesLog()
        val id=UUID(11,42)
        log.bind(id,54,5,1,null)
        fun frame(at:Long,lumen:Int,until:Long=122,shown:Boolean=true,wood:Int=0) =
            log.read(at,at*100,100,0,1,lumen,0,wood,0L,false,catchUntil=until,shownCatch=shown)
        frame(1,0,0,false)
        frame(2,1)
        check(log.visible==null && log.history()==listOf("+1 Lumen"))
        frame(3,1)
        frame(4,2)
        check(log.visible?.text=="+2 Lumen" && log.history()==listOf("+2 Lumen"))
        frame(140,3,260,false)
        check(log.visible?.text=="+1 Lumen")
        frame(269,4,389,wood=1)
        check(log.visible?.item==FieldItem.TIMBER && log.history()[1]=="+1 Lumen")
        frame(400,6,520)
        check(log.visible?.text=="+2 Lumen")
        log.bind(id,54,6,1,null)
        frame(1,6,0,false)
        frame(400,7,520)
        check(log.label==null && log.history()==listOf("+1 Lumen"))
    }

    fun verify() {
        landedCatch()
        toolChanges()
        val world=UUID(7,8)
        val header=ByteBuffer.allocate(34).putInt(0x56504331).putShort(5).putShort(5)
            .putLong(7).putLong(8).putLong(541).put(2).put('F'.code.toByte()).array()
        check(FieldNotices.worldId(header)==world)
        check(FieldNotices.worldId(header.copyOf(33))==null)
        check(FieldNotices.worldId(header.copyOf().also { it[33]=0 })==null)
        check(FieldNotices.worldId(null)==null)

        val paired=FieldNoticesLog()
        paired.bind(world,541,23,1,null)
        fun record(tick:Long,earth:Int,stone:Int,note:SeamNote?=null)=
            paired.read(tick,tick*100,70,earth,0,0,stone,0,0,false,note)
        val wash=SeamNote("","",MineResult.MINED,1,2,2,1,1,MinedOre.FLINT,amount=2)
        val ironPair=SeamNote("","",MineResult.MINED,3,4,3,1,1,MinedOre.IRON,amount=2)
        record(1,0,0)
        record(2,1,0,wash)
        check(paired.visible?.text=="+2 Flint")
        record(3,1,1,ironPair)
        check(paired.visible?.text=="+2 Iron")
        record(4,1,1,ironPair)
        record(5,1,2,SeamNote("","",MineResult.MINED,3,4,5,1,1,MinedOre.IRON))
        check(paired.history()==listOf("+3 Iron","+2 Stone","+2 Flint","+1 Earth"))
        val coldPairs=FieldNoticesLog()
        coldPairs.bind(world,541,24,5,paired.encode())
        check(coldPairs.history()==paired.history() && coldPairs.visible==null)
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
        presentedHud()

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

    private fun presentedHud() {
        // Compact API 37, 541 x 1036 playable area, 100 px above it.
        // Shelter complete used to cover the second and third field actions.
        val deck=nightLayout(541,1036,1.3125f,false,false,100)
        val seal=checkNotNull(deck.noticeSpace(243,51))
        check(seal==NightBox(149,143,243,51))
        val scene=FieldNoticeSpace()
        fun stage() {
            scene.begin(541,1036)
            scene.reserve(5.25f,141.75f,383.25f,204.75f) // Trail + actions
            scene.reserve(27f,204.75f,514f,229f) // return-point status
        }
        stage()
        check(scene.publish() && scene.blocks(seal))
        val safe=checkNotNull(deck.noticeSpace(243,51,scene))
        check(safe.y>229 && !scene.blocks(safe) && deck.boxes.none(safe::overlaps))
        stage()
        check(!scene.publish())
        scene.begin(541,1036)
        scene.reserve(0f,0f,541f,450f)
        check(!scene.blocks(safe)) // an unpresented draft cannot dislodge a live notice
        check(scene.publish() && deck.noticeSpace(243,51,scene)==null)
        scene.begin(541,1036)
        check(scene.publish() && deck.noticeSpace(243,51,scene)==seal)

        for((w,h) in listOf(320 to 560,740 to 320,440 to 450,720 to 700,1344 to 700))
        for(mirror in listOf(false,true))for(lower in listOf(false,true))for(scale in listOf(100,135)) {
            val layout=nightLayout(w,h,1f,lower,mirror,scale)
            check(layout.noticeSpace(145,38,scene)==null || scene.matches(layout))
            val top=if(layout.upper)2f*layout.unit+12f else layout.unit+8f
            for(rows in 1..3) {
                scene.begin(w,h)
                scene.reserve(4f,top,292f,top+48f*rows)
                scene.reserve(w-107f,top,w-4f,top+61f)
                scene.publish()
                val box=layout.noticeSpace(145,38,scene)
                if(h>=560 && w>=720)checkNotNull(box)
                if(box!=null) {
                    check(!scene.blocks(box) && layout.boxes.none(box::overlaps))
                    check(box.y+box.h<=h*2/5 && box.x>=0 && box.x+box.w<=w)
                }
            }
        }
        // A real editor move puts Jump at the preferred location.
        stage()
        scene.publish()
        val moved=deck.adjusted(5,safe.x+120,safe.y+32,64,63)
        check(moved!==deck && moved.boxes[5].overlaps(safe))
        val shifted=checkNotNull(moved.noticeSpace(243,51,scene))
        check(moved.boxes.none(shifted::overlaps) && !scene.blocks(shifted))
        val log=FieldNoticesLog()
        log.bind(null,541,23,1,null)
        log.read(1,100,100,0,0,0,0,0,0,false)
        log.event(FieldItem.SHELTER,23,150)
        check(log.visible?.text=="Shelter complete")
        log.read(2,200,100,1,0,0,0,0,0,true)
        log.event(FieldItem.RECIPE,23,250)
        check(log.visible==null && log.history().first()=="New recipe")
        println("FIELD_NOTICE_SPACE_PASS compact $seal -> $safe remapped $shifted")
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
