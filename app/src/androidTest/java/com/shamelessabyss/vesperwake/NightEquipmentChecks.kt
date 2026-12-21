// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.*

/** JVM-readable display tests. No world, inventory, gameplay or save fixture. */
internal object NightEquipmentChecks {
    @JvmStatic fun main(args:Array<String>) {
        verify()
        verifyMap()
        verifySound()
        println("NIGHT_PACK_INDEX_PASS 9 slots, 25 patterns, cross-hand warnings, ammunition, validation and isolation")
        println("NIGHT_MAP_PASS visibility, signed coordinates, viewport, session, marker, Lumen budget, retention")
        println("NIGHT_SOUND_PASS material, receipt, ammunition, proximity throttling and combat transitions")
    }

    fun verifySound() {
        for(cue in Moonwake.entries) for(cave in listOf(false,true)) for(biome in Biome.entries) {
            val score=NightSound.score(.31,Weather.CLEAR,cave,biome,cue)
            val fallback=AudioEnvironment.from(.31,Weather.CLEAR,cave,cue,biome).musicStream
            val nativeGain=if(cue==Moonwake.QUIET)checkNotNull(fallback).gain else cue.gain
            check(score.id in 1..4 && score.gain==(nativeGain*100f).toInt())
            if(cue==Moonwake.RAIN)check(score.gain==20)
            if(cue==Moonwake.CLEAR_NIGHT) check(score.id==4)
            if(cue==Moonwake.QUIET && cave) check(score.id==3)
        }
        check(NightSound.score(Double.NaN,Weather.CLEAR,false,Biome.LANTERNFEN,Moonwake.QUIET).gain==0)
        check(NightSound.tread(GlassCue.STEP)==EidolithNativeRuntime.SOUND_FOOTSTEP)
        check(NightSound.tread(GlassCue.STEP_MOSS)==18 && NightSound.tread(GlassCue.STEP_EARTH)==19)
        check(NightSound.tread(GlassCue.STEP_STONE)==20)
        check(NightSound.accepted(88,2)==21 && NightSound.accepted(88,6)==22)
        check(NightSound.accepted(88,(1 shl 22) or 16)==22)
        check(NightSound.accepted(80,0)==null && NightSound.accepted(89,0)==null)
        val ear=NightSound.Listener()
        val p=IntArray(28).apply { this[0]=0x574c4431; this[1]=16; this[2]=-24; this[3]=32 }
        fun listen(sid:Long,t:Long,prior:IntArray?=null)=ear.observe(sid,t,0.0,1.0,prior,p)
        check(listen(1,70)==null && listen(1,549)==null)
        check(listen(1,550)==NightSound.Voice(24,2,.32f,-1.5f,1f))
        check(listen(1,551)==null && listen(2,2000)==null)
        p[2]=500
        check(listen(2,2500)==null)
        p[14]=1; p[11]=3; p[16]=2
        val prior=p.copyOf()
        p[16]=1
        check(listen(2,2501,prior)?.id==27 && listen(2,2502,p)==null)
    }

    fun verifyMap() {
        val chart=NightChart()
        val cols=27
        val height=17
        val cells=IntArray(cols*height)
        val geology=ByteArray(cells.size)
        val center=8*cols+13
        val marks=listOf(Trailmark(31,-70,20))
        fun sample(sid:Long,time:Long,x:Int,light:PrismaVisibilityMask?=null,focused:Int?=31) {
            chart.observe(sid,time,x+.5,20.2,time,x-13,12,cols,height,cells,geology,light,
                null,null,marks,focused,null,Biome.LANTERNFEN,24f,16f)
        }
        cells[center+2]=Tile.LUMEN.ordinal
        cells[center+1+cols]=Tile.MOSS.ordinal
        cells[center+1+2*cols]=Tile.STONE.ordinal
        geology[center-2]=8
        sample(1,20,-1)
        check(chart.cell(-1,20)==NightChart.TRACK && chart.cell(-3,20)==NightChart.WATER)
        check(chart.cell(1,20)==NightChart.ROCK && chart.cell(2,20)==0)
        check(chart.cell(0,21)==NightChart.GRASS && chart.cell(0,22)==0)
        check(chart.cell(-12,20)==0 && chart.bearing?.id==31)
        val viewport=chart.fit(200,120)
        val original=chart.pixels(200,120,viewport)
        cells[center+2]=Tile.STONE.ordinal
        sample(1,40,-1)
        check(original.contentEquals(chart.pixels(200,120,viewport)))
        sample(2,80,10,PrismaVisibilityMask(BooleanArray(cols*height)),null)
        check(chart.cell(-1,20)==0 && chart.cell(7,20)==0 && chart.bearing==null)
        sample(2,1,100)
        check(chart.cell(10,20)==0 && chart.cell(100,20)==NightChart.TRACK)
        val batch=LumenQuadBatch(1536,320)
        val atlas=LumenUiAtlas.bake()
        chart.mini(batch,atlas,600f,52f,1f,245f,410f)
        check(batch.count in 6..80 && batch.dropped==0)
        chart.mini(batch,atlas,600f,52f,1f,50f,410f)
        chart.miniEnabled=false
        val count=batch.count
        chart.mini(batch,atlas,600f,52f,1f,245f,410f)
        check(batch.count==count)
        chart.miniEnabled=true
        while(batch.count<1140) batch.rect(0f,0f,1f,1f,-1)
        chart.mini(batch,atlas,600f,52f,1f,245f,410f)
        check(batch.count==1140 && batch.dropped==0)
        for(i in 0..900) sample(3,i.toLong(),i*48-6000)
        check(chart.sheetCount==NightChart.LIMIT && chart.cell(-6000,20)==0)
        check(chart.cell(900*48-6000,20)==NightChart.TRACK)
        check(chart.pixels(300,100,chart.fit(300,100)).size==30_000)
    }

    fun verify() {
        val invalid=NightStores.from(IntArray(28),IntArray(2),IntArray(0),IntArray(1))
        check(invalid.home==null && invalid.dropped==null && invalid.supplies.isEmpty())
        val market=IntArray(28).apply {
            this[0]=RootsPanel.QUERY; this[7]=80; this[8]=42; this[11]=-1; this[12]=1
            this[13]=3; this[21]=-12; this[22]=33; this[27]=2; this[3]=161; this[4]=162
        }
        val cabin=market.copyOf().apply { this[17]=3; this[18]=-8; this[19]=13 }
        val kit=market.copyOf().apply { this[9]=0x07080102; this[18]=6; this[27]=25 }
        val stores=NightStores.from(market,cabin,kit,intArrayOf(2,14,15,16))
        check(stores.home==NightStores.Location("Repair home",-8,12))
        check(stores.dropped==NightStores.Location("Pack",-12,33))
        check(stores.recovery.last().contains("Coins") && stores.market.none { it.contains("lamps") })
        check(stores.supplies.first().contains("8589934591"))
        check(stores.supplies.any { it.contains("Silver 7") && it.contains("Amber 2") })
        check(stores.market.none { it.contains("line") })
        market[27]=256 or 512 or 1024
        check(NightStores.from(market,null,null,null).market.contains("A bite on your line"))
        market.fill(0)
        check(stores.dropped?.x==-12)
        val actions=listOf("Jump","Guard","Use","Pause","Survey","Pack","Craft","Journal")
        val sprites=actions.map { checkNotNull(nightButtonPixels(it)) }
        check(sprites.all { it.size==256 && it.count { pixel-> pixel!=0 } in 40..190 })
        check(sprites.distinctBy { it.contentHashCode() }.size==actions.size)
        check(nightButtonPixels("Future action")==null)
        check(com.shamelessabyss.vesperwake.core.Tile.entries.take(5).map(::nightToolArt).toSet()==(-4..0).toSet())
        val links=NightLinks(null)
        check(!links.any && !links.assign(-1,"kit.3") && !links.assign(0,"stock.AIR|kit.1"))
        check(links.assign(0,"stock.MOSS") && links.assign(1,"plan.press-stone"))
        check(links.assign(1,"stock.MOSS") && links.encode()=="plan.press-stone|stock.MOSS|")
        check(links.assign(2,"kit.11") && links.assign(0,"kit.11"))
        val again=NightLinks(links.encode())
        check(again[0]=="kit.11" && again[1]=="stock.MOSS" && again[2]=="plan.press-stone")
        again.clear(0)
        check(again[0]==null && links[0]=="kit.11")
        check(!NightLinks("bad|bad").any && NightLinks("kit.1|kit.1|")[1]==null)
        // Independent of the grouping used in the Android menu. Matches kit.rs SLOTS.
        val masks=listOf(setOf(1,2,13,14,15,16,23),setOf(3,4,5),setOf(6),setOf(7),setOf(8,22),
            setOf(9),setOf(10),setOf(11,24,25),setOf(21))
        check(WornSlot.entries.map { it.patterns.toSet() }==masks)
        fun page(vararg equipped:Int):IntArray {
            val words=IntArray(28)
            words[0]=RootsPanel.QUERY
            words[2]=1
            for(slot in masks) {
                val active=slot.singleOrNull { it in equipped } ?: 0
                for(id in slot) {
                    val amount=if(id in 3..5) 18 else 1
                    words[id+2]=(active shl 17) or (if(id==active)65536 else 0) or (amount shl 8)
                }
            }
            return words
        }
        val old=page(1,3,6,7,22,9,10,24,21)
        val book=checkNotNull(NightEquipment.from(old))
        check(book.patterns.size==25 && !book.reserveOffhand())
        check(WornSlot.entries.all { book.worn(it)!=null })
        val ammo=checkNotNull(book.worn(WornSlot.AMMO))
        check(book.count(ammo)==18 && book.inspect(ammo).contains("bow"))
        check(book.inspect(book.patterns.single { it.id==23 }).contains("stows the buckler"))
        check(book.inspect(book.patterns.single { it.id==8 }).contains("Hollow Mail"))
        old.fill(0)
        check(book.count(ammo)==18 && book.worn(WornSlot.BODY)?.id==22)
        val bow=checkNotNull(NightEquipment.from(page(23,4)))
        check(bow.reserveOffhand())
        check(bow.inspect(checkNotNull(bow.worn(WornSlot.HAND))).contains("18 shots"))
        check(bow.inspect(bow.patterns.single { it.id==6 }).contains("stows Marrow Bow"))
        check(NightEquipment.from(IntArray(27))==null && NightEquipment.from(old)==null)
        check(NightEquipment.from(page(2,6))==null)
        check(NightEquipment.from(page(2).apply { this[3]=0 })==null)
        check(NightEquipment.from(page(2).apply { this[4]=this[4] and 0xff00.inv() })==null)
        check(NightEquipment.from(page(1).apply { this[4]=this[4] or 65536 })==null)
        check(NightEquipment.from(page(3).apply { this[5]=this[5] or 0xff00 })==null)
        check(NightEquipment.from(page().apply { this[14]=65536 })==null)
    }
}
