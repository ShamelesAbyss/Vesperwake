// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.MobileIntent
import com.shamelessabyss.vesperwake.core.WorldPoint

/** The same idle, pre-warning and duel word layout read by the live HUD. */
internal object AfflictionChecks {
    private val stock=BackpackCatalog.fromStock(1,0,2,0,false)
    private val trail=IntArray(28).apply { this[27]=0x54524c31 }
    private val panel=RootsPanel(0,IntArray(28).apply { this[7]=100 },
        IntArray(0),IntArray(0),IntArray(28).apply { this[9]=3 })
    private fun idle(kind:Int)=IntArray(28).apply { this[0]=0x574c4431;this[24]=kind }
    private fun road(p:IntArray,s:SiteSurvey?=null)=WaterRoad(trail,6,p,panel,s)
    private fun guide(p:IntArray,s:SiteSurvey?=null)=HuntGuide(road(p,s),stock)

    fun verify() {
        val choir=HuntNotes.routes[6]
        val saint=HuntNotes.routes[7]
        val old=idle(0).apply { this[9]=81;this[26]=82 }
        check(road(old).command(4)=="Chime / Null" && road(old).command(5)=="Chime / Rot")
        check("permanent" in guide(old).objective())
        check("Chime / Null" in guide(old).directions(choir))
        check("Chime / Rot" in guide(old).directions(saint))
        for(kind in 1..3) {
            val p=idle(kind)
            check(!road(p).permits(4) && "3 stone" in road(p).status().orEmpty())
            p[9]=99
            val copy=p.copyOf()
            val r=road(p)
            check(r.slot(4)==99 && r.command(4)=="Awaken Chime" && r.permits(4))
            check(r.shortcutCount==2 && r.shortcut(1)==4)
            check("3 stone" in r.status().orEmpty())
            check(SeamGarden.name(kind) in guide(p).heading())
            check("short 2" in guide(p).supplies(HuntNotes.routes.first()).single())
            check("choose" !in guide(p).heading())
            check(!guide(p).absent(7)==(kind!=2) && !guide(p).absent(8)==(kind!=1))
            check(guide(p).alternative(22)==if(kind==2)23 else 0)
            check(guide(p).alternative(23)==if(kind==1)22 else 0)
            check(p.contentEquals(copy))
            p[9]=81;p[26]=82
            check(!road(p).permits(4) && !road(p).permits(5))
            p[9]=99;p[26]=0;p[22]=1
            check(!road(p).permits(4))
        }
        check(NightSound.accepted(99,0)==EidolithNativeRuntime.SOUND_BELL)
        val signs=idle(3).apply { this[13]=16;this[15]=1;this[26]=94 }
        check(guide(signs).sign==choir && guide(signs).next==choir && !guide(signs).canCall(7))
        check("16 tiles east" in guide(signs).objective())
        signs[13]=-1;signs[15]=2
        check(guide(signs).sign==saint && "one tile west" in guide(signs).objective())
        for((index,value) in listOf(8 to 84,13 to 55,13 to -97,11 to 1,12 to 64,14 to 1,15 to 4,19 to 1,20 to -1,22 to 8,
            23 to 1,24 to 2,25 to 61,26 to 85,26 to 90,13 to Int.MIN_VALUE)) {
            check(guide(signs.copyOf().apply { this[index]=value }).sign==null)
        }
        val p=idle(3).apply { this[9]=92; this[12]=7; this[22]=1; this[23]=3 }
        check(guide(p).missingHunt(22)==choir && guide(p).missingHunt(23)==saint)
        val grove=NightHeading("Moonfir Grove",'1',-19,-1,0)
        val shaft=NightHeading("Honey Saint",'2',72,8,0)
        val one=SiteSurvey(1,grove,listOf(grove))
        check(guide(p,one).landmark(choir)==null)
        check(guide(p,one).landmark(saint)?.x==-19)
        val both=SiteSurvey(3,shaft,listOf(grove,shaft))
        val paired=road(p,both).sites!!
        check(paired===road(p,both).sites && paired.current?.title=="Crystal Chamber")
        check(guide(p,both).landmark(choir)?.x==72)
        check(guide(p,both).landmark(saint)?.title=="Amber Orchard")
        check(both.current===shaft && both.places.first()===grove)
        p[13]=-9;p[15]=1
        check(guide(p).next==choir && "9 tiles west" in guide(p).directions(choir))
        check("W 9" in road(p).status().orEmpty())
        p[12]=0x47;p[23]=4
        check(guide(p).missingHunt(22)==null && SeamGarden.bearingTarget(p)==0)
        p[13]=13;p[15]=2
        check(guide(p).next==saint && "13 tiles east" in guide(p).directions(saint))
        check("E 13" in road(p).status().orEmpty())
        for((index,value) in listOf(11 to 8,14 to 1,25 to 61,26 to 90,15 to 3,13 to Int.MIN_VALUE)) {
            check(SeamGarden.bearingTarget(p.copyOf().apply { this[index]=value })==0)
        }
        val done=idle(3).apply { this[12]=0x3ff;this[22]=17;this[23]=8 }
        val ending=checkNotNull(NightfallEnding.read(done))
        check(ending==NightfallEnding.CONVERGENCE && "eight seals" in ending.story)
        check("All ten" in guide(done).heading() && guide(done).next==null)
        check((1..10).all { guide(done).claimed(it) })
        for(id in 1..10) {
            val missing=done.copyOf()
            missing[12]=missing[12] xor (1 shl (id-1))
            if(id<=8)missing[23]--
            check(NightfallEnding.read(missing)==null && guide(missing).next?.id==id)
        }
        for((index,value) in listOf(23 to 7,14 to 1,26 to 90,22 to 1,24 to 2)) {
            check(NightfallEnding.read(done.copyOf().apply { this[index]=value })==null)
        }
        val kit=IntArray(28).apply {this[25]=13;this[13]=2}
        val page=RootsPanel(5,kit,IntArray(0),IntArray(0))
        for(id in 21..25) {
            kit[15]=id
            check(HuntNotes.routes[dawnHunt(id)-1].title in page.kitStatus())
        }
        TrailJournalChecks.verify()
        checkTiny541()
        checkSeams()
        checkPerch()
        val trail=road(idle(1))
        val parked=MobileIntent(aimActive=true,point=WorldPoint(3.5,2.5))
        fun lesson(tick:Long=899L,manual:Boolean=false,touch:MobileIntent=MobileIntent(),
                   pad:ExternalAxes=ExternalAxes(),pointing:Boolean=false,resolved:MobileIntent=parked,
                   working:Boolean=false,upgraded:Boolean=false)=
            trail.pickLesson(tick,manual,touch,pad,pointing,resolved,working,upgraded)
        val aiming=MobileIntent(aimActive=true)
        for(stage in 0..2) {
            val cabin=Homestead(42,6,1,1,IntArray(13),IntArray(13),4,stage)
            val bank=WaterRoad(this.trail,6,idle(1),panel,house=cabin)
            for(manual in listOf(false,true))check(
                bank.pickLesson(30L,manual,aiming,ExternalAxes(),false,parked,false,false)==(stage==0))
        }
        check(lesson(touch=aiming) && lesson(pad=ExternalAxes(aimY=0.5)) && lesson(pointing=true))
        check(!lesson() && !lesson(touch=MobileIntent(moveAxis=1.0),resolved=aiming))
        check(!lesson(touch=aiming,working=true) && !lesson(touch=aiming,upgraded=true))
        check(!lesson(tick=900,touch=aiming))
        check(lesson(tick=24000,manual=true,resolved=MobileIntent(),upgraded=true))
        check(!lesson(tick=24000,manual=true,touch=aiming,upgraded=true,resolved=parked.copy(mineRequested=true)))
        println("AFFLICTIONS_PASS Chime, directions, two local palettes, contested tips, eight seals, both relic gates")
    }

    // Reproduce observed fields on the native Tiny 541 Convergence journey.
    // The center of the same bank can switch while the global world stays 3.
    private fun checkTiny541() {
        val p=idle(3).apply { this[22]=1;this[13]=16;this[15]=1 }
        check("16 tiles east" in guide(p).directions(HuntNotes.routes[6]))
        p[12]=0x40;p[23]=1;p[13]=0;p[15]=3
        p[19]=0x42578401;p[26]=98
        check(guide(p).claimed(7) && !guide(p).claimed(8))
        check(SeamGarden.contested(p) && !SeamGarden.echo(p))
        check(road(p).prompt()=="Contested Rot" && "Heal" in road(p).status().orEmpty())
        p[19]=0x42574403;p[26]=0
        check(SeamGarden.contested(p) && SeamGarden.echo(p))
        check(road(p).prompt()=="Contested Nullbloom" && "Keep 2" in road(p).status().orEmpty())
        p[19]=0;p[15]=0;p[12]=0xc0;p[23]=2
        check(guide(p).claimed(7) && guide(p).claimed(8))
        check(guide(p).missingHunt(22)==null && guide(p).missingHunt(23)==null)
    }

    private fun checkPerch() {
        val p=idle(0).apply { this[11]=4;this[21]=-3;this[26]=85 }
        fun render(x:Double=42.5,tick:Long=0,spare:Int=18,expected:Int=18):FloatArray {
            val b=LumenQuadBatch(21,21-spare)
            road(p).manifestation(b,128f,96f,42.5,-1.0,24f,x,-1.72,tick)
            check(b.count==expected && b.dropped==0)
            return b.floats
        }
        val still=render()
        check(still.contentEquals(render(42.83)))
        check(!still.contentEquals(render(tick=30)))
        render(spare=17,expected=0)
        p[21]=-8
        check(still.contentEquals(render()))
        p[21]=-9
        render(expected=0)
        p[21]=-2
        render(expected=0)
        p[21]=-3
        p[0]=0
        render(expected=0)
        p[0]=0x574c4431
        p[26]=90
        p[21]=42
        p[22]=-1
        check(road(p).prompt()=="Tempest Scribe" && road(p).status()=="Watch for the first mark")
        val called=render()
        p[21]=-42
        p[22]=0
        check(called.contentEquals(render()) && !called.contentEquals(still))
    }

    private fun checkSeams() {
        fun encode(p:IntArray,room:Int=47):FloatArray {
            val batch=LumenQuadBatch(room)
            SeamGarden.draw(p,batch,128f,96f,87.0,-18.0,16f,87.5,-18.72,12L)
            val expected=if(room<47 || !SeamGarden.present(p))0 else if(SeamGarden.sheltered(p))47 else 40
            check(batch.count==expected && batch.dropped==0)
            return batch.floats
        }
        for(local in 1..2)for(lamp in listOf(1,5)) {
            val single=idle(local).apply {
                this[19]=0x42571f00 or lamp
                this[22]=1
                if(lamp==5)this[11]=6+local else this[26]=96+local
            }
            val both=single.copyOf().apply {
                this[24]=3
                if(local==2)this[19]=this[19] or 0x8000
            }
            check(encode(single).contentEquals(encode(both)))
            check(road(single).prompt()==road(both).prompt())
            if(lamp==1) {
                check("30s" in road(both).status().orEmpty())
                both[26]=0
                both[19]=both[19] or 16384
                check((if(local==1)"Keep 2 for Choir" else "Keep 1 for Saint") in road(both).status().orEmpty())
                both[19]=both[19] and 16384.inv()
                both[22]=0
                check("before brewing" in road(both).status().orEmpty())
                check(!SeamGarden.wayside(both))
                val pair=both.copyOf().apply { this[26]=96+local;this[9]=99 }
                check(SeamGarden.wayside(pair) && !SeamGarden.restored(pair))
                val hint=road(pair).status().orEmpty()
                check("30s" in hint && "lift" !in hint && "Chime" !in hint)
                check(("Heal" in hint)==(local==2))
                check(road(pair).prompt().startsWith("Wayside"))
                check(!encode(pair).contentEquals(encode(both)))
                val kept=pair.copyOf().apply { this[26]=0;this[19]=this[19] or 16384 }
                check(SeamGarden.wayside(kept) && "Keep " in road(kept).status().orEmpty())
                check(!encode(kept).contentEquals(encode(pair)))
                check(!SeamGarden.wayside(pair.copyOf().apply { this[14]=1 }))
                check(!SeamGarden.wayside(pair.copyOf().apply { this[22]=1 }))
                check(!SeamGarden.wayside(pair.copyOf().apply { this[26]=99-local }))
                check(!SeamGarden.wayside(pair.copyOf().apply { this[19]=this[19]+2 }))
            }
            if(lamp==1) {
                val well=single.copyOf().apply {
                    this[15]=4;this[19]=this[19] or 8192;this[23]=6
                    this[12]=31 or (1 shl (5+local))
                }
                check(SeamGarden.restored(well) && road(well).prompt()=="Dawnwell")
                check("60s" in road(well).status().orEmpty())
                check(!encode(well).contentEquals(encode(single)))
                encode(well,46)
                for((word,value) in listOf(14 to 2,25 to 61,23 to 5,22 to 0,15 to 3,19 to single[19])) {
                    check(!SeamGarden.restored(well.clone().apply {this[word]=value}))
                }
                well[24]=3;well[15]=7;well[12]=1023;well[23]=8;well[22]=17
                if(local==2)well[19]=well[19] or 0x8000
                check(SeamGarden.contested(well) && road(well).prompt()=="Twinroot Dawnwell")
                check(SeamGarden.bearingTarget(well)==0 && "90s" in road(well).status().orEmpty())
                encode(well)
            }
            both[15]=3
            check(SeamGarden.contested(both) && "Contested" in road(both).prompt())
            check(!encode(single).contentEquals(encode(both)))
            check(encode(both).contentEquals(encode(both)))
            encode(both,46)
            both[25]=61
            check(!SeamGarden.contested(both))
            both[26]=90
            check(!SeamGarden.present(both))
            encode(both)
        }
    }
}
