// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Tiny 142, recorded HZN1 rows on the descent and powered return. */
internal object ReliquaryCueChecks {
    @JvmStatic fun main(args:Array<String>)=verify()

    fun verify() {
        val landing=intArrayOf(0x485a4e31,19,0,8231,211,6,301,6,0,0,0,0,384,8,0,0,0,0,
            0,0,0,0,1,17,1,1,2,1077149696)
        val weights=8192
        val power=weights or 2048
        val ride=power or 4096
        val lamps=landing.copyOf().apply { this[2]=2;this[24]=3;this[27]=power }
        val rising=lamps.copyOf().apply { this[27]=1077164032 }
        check(rising[27]==(ride or landing[27]))
        val fir=NightHeading("Twin firs",'1',211,6,1)
        val chapel=NightHeading("Honey Saint",'2',301,76,1)
        val unseen=SiteSurvey(1,null,listOf(fir))
        val inside=SiteSurvey(3,chapel,listOf(fir,chapel))
        val outside=SiteSurvey(3,null,inside.places)
        val hearth=IntArray(28).apply { this[0]=RootsPanel.QUERY;this[7]=100 }
        fun panel(mount:Boolean=false,hook:Boolean=false,down:Boolean=false)=
            RootsPanel(0,hearth,IntArray(0),IntArray(0),riding=mount,hooked=hook,crouched=down)
        val trail=IntArray(28).apply { this[27]=0x54524c31;this[10]=3 }
        fun cue(marks:List<HorizonMark>,sites:SiteSurvey,root:RootsPanel=panel(),
                hunt:Boolean=false,dodge:Boolean=false):ReliquaryCue {
            val wild=IntArray(28).apply { this[0]=0x574c4431;if(hunt)this[14]=1 }
            return ReliquaryCue.read(WaterRoad(trail,7,wild,root,sites,landmarks=marks),dodge)
        }
        fun wing(pose:Int,action:Int)=IntArray(28).apply {
            this[0]=0x4e4a5231; this[1]=pose; this[2]=-1248; this[3]=-832
            this[4]=-1; this[5]=239; this[6]=action
        }
        fun flight(bird:Nightjar?,evade:Boolean=false)=ReliquaryCue.read(
            WaterRoad(trail,7,IntArray(28),panel(),unseen,nightjar=bird),evade)
        val loom=0x4c4f4f4d
        for(side in intArrayOf(-1,1)) {
            fun silk(state:Int,root:RootsPanel=panel(),evade:Boolean=false,session:Long=7L,
                     bird:Nightjar?=null,damaged:Boolean=false):ReliquaryCue {
                val p=IntArray(28)
                intArrayOf(0x56454c31,-19,44,side,-19+side*5,34,36,-19-side,43,1,15,239,state).copyInto(p,15)
                if(damaged)p[19]++
                return ReliquaryCue.read(WaterRoad(trail,session,IntArray(28),root,unseen,
                    nightjar=bird,velvet=Velvetdeep.read(p)),evade)
            }
            val gold=silk(loom)
            check(gold==ReliquaryCue.SILK && gold.button && gold.label=="Silk" && "Jump again" in gold.spoken)
            for(signal in intArrayOf(0,1,2,loom-1))check(silk(signal)==ReliquaryCue.NONE)
            for(stopped in listOf(panel(true),panel(hook=true),panel(down=true)))
                check(silk(loom,stopped)==ReliquaryCue.NONE)
            check(silk(loom,evade=true)==ReliquaryCue.NONE && silk(loom,session=0)==ReliquaryCue.NONE)
            check(silk(loom,damaged=true)==ReliquaryCue.NONE)
            check(silk(loom,bird=Nightjar.read(wing(1,2)))==ReliquaryCue.FOLD)
        }
        val live=wing(1,2)
        val bird=checkNotNull(Nightjar.read(live))
        live.fill(0)
        check(flight(bird)==ReliquaryCue.FOLD && flight(bird,true)==ReliquaryCue.NONE)
        check(flight(Nightjar.read(wing(0,1)))==ReliquaryCue.GLIDE)
        for(p in arrayOf(live,wing(1,1),wing(3,2),wing(5,0),wing(0,1).apply { this[5]=240 },
                wing(2,0).apply { this[4]=0 },IntArray(0)))check(Nightjar.read(p)==null)
        val ears=NightSound.Listener()
        val singing=checkNotNull(Nightjar.read(wing(3,0)))
        val quiet=IntArray(28).apply { this[0]=0x574c4431 }
        fun heard(t:Long,prior:Nightjar?)=ears.observe(9,t,-21.5,-9.72,null,quiet,singing,prior)
        check(heard(0,null)==null && heard(479,null)==null)
        val voice=checkNotNull(heard(480,null))
        check(voice.id==NightSound.CALL && voice.dx==2f && voice.dy<0f)
        check(heard(500,null)==null && heard(960,singing)==null)
        val scene=LumenQuadBatch(2,1)
        for(side in listOf(-1,1))for(stage in 0..2) {
            val p=IntArray(28).apply {
                intArrayOf(0x57484c31,-10,44,stage,side,-10+2*side,43,239,2).copyInto(this)
            }
            val whale=checkNotNull(Chandelier.read(p))
            check(whale.fossil && whale.mural && !whale.sun && !whale.reef && "copper" in whale.whaleHint)
            for(front in listOf(false,true)) {
                whale.draw(scene,100f,100f,-9.5,43.0,32f,true,front)
                check(scene.count==1 && scene.flags[0]==8 && scene.floats[0]==100f &&
                    scene.floats[1]==132f && scene.floats[4]==stage.toFloat() &&
                    scene.floats[5]==side.toFloat() && scene.floats[15]==(if(front)13f else 12f))
                scene.clear()
            }
            for((w,v) in listOf(4 to 0,5 to -10,6 to 44,7 to 240,8 to 1,8 to 4))
                check(Chandelier.read(p.copyOf().apply { this[w]=v })==null)
        }
        // SUN1. The arrow is only allowed beside the actual crystal.
        val sun=IntArray(28).also { intArrayOf(0x53554e31,28,53,2,-1,27,53,91).copyInto(it) }
        val lens=checkNotNull(Chandelier.read(sun))
        check(lens.sun && !lens.reef)
        lens.draw(scene,300f,300f,28.5,52.0,24f,false)
        check(scene.count==1 && scene.flags[0]==8 && scene.floats[0]==300f &&
            scene.floats[1]==324f && scene.floats[3]==91f && scene.floats[4]==2f &&
            scene.floats[5]==-1f && scene.floats[8]==0f && scene.floats[15]==10f)
        scene.clear()
        for((slot,value) in listOf(1 to Int.MAX_VALUE,2 to -4097,3 to 0,3 to 1,4 to 1,
                4 to 0,5 to 29,6 to 52,7 to 240,8 to 1))
            check(Chandelier.read(sun.copyOf().apply { this[slot]=value })==null)
        // Tiny 142. The lamp by the excavation reveals a copper face.
        val copper=IntArray(28).also { intArrayOf(0x43484e31,41,14,2,2,38,15,239,1).copyInto(it) }
        val page=copper.copyOf()
        val cap=checkNotNull(Chandelier.read(page))
        page.fill(0)
        cap.draw(scene,300f,300f,41.5,14.0,24f,true)
        check(scene.count==1 && scene.flags[0]==8 && scene.floats[0]==300f &&
            scene.floats[1]==300f && scene.floats[3]==239f && scene.floats[4]==2f &&
            scene.floats[5]==1f && scene.floats[6]==2f && scene.floats[8]==1f &&
            scene.floats[9]==-3f && scene.floats[10]==1f && scene.floats[15]==9f)
        cap.draw(scene,300f,300f,41.5,14.0,24f,true)
        check(scene.count==1 && scene.dropped==0)
        scene.clear()
        for(side in intArrayOf(-1,1)) {
            val hit=IntArray(28)
            intArrayOf(0x43484e31,43,14,2,3,43+3*side,15,239,0,-8*side).copyInto(hit)
            val c=checkNotNull(Chandelier.read(hit))
            check(c.tuned && c.overtoneHint.contains((43+3*side).toString()+", 15"))
            for((word,value) in listOf(3 to 0,4 to 2,5 to 43,6 to 16,8 to 3,9 to 8*side,9 to 7))
                check(Chandelier.read(hit.copyOf().apply { this[word]=value })==null)
            hit[9]=0
            check(Chandelier.read(hit)?.tuned==false)
            c.draw(scene,300f,300f,43.5,14.0,24f,false)
            check(scene.count==1 && scene.floats[7]==-8f*side && scene.floats[8]==0f &&
                scene.floats[9]==3f*side && scene.floats[15]==9f)
            scene.clear()
        }
        for(side in intArrayOf(-1,1))for(stage in 0..5) {
            val p=IntArray(28)
            p[0]=0x53494c31;p[1]=-131;p[2]=1;p[3]=stage;p[4]=side;p[7]=239
            if(stage<4) {
                p[5]=if(stage==3)-131 else -131+side
                p[6]=if(stage==1 || stage==2)2 else 1
            } else {
                p[8]=if(stage==5)1000 else 500
                p[9]=p[8]
            }
            val screened=Chandelier.read(p.copyOf().apply { this[11]=1 })
            check((screened!=null)==(stage==0 || stage==1 || stage==3))
            val wash=checkNotNull(Chandelier.read(p))
            check(wash.pan && wash.mural && !wash.fossil && !wash.sun && wash.washHint.isNotBlank())
            check(wash.sealAt(-131,1)==(stage==3) && !wash.sealAt(-130,1))
            for(front in listOf(false,true)) {
                scene.clear()
                wash.draw(scene,300f,300f,-130.5,1.0,24f,false,front)
                check(scene.count==1 && scene.floats[4]==stage.toFloat() &&
                    scene.floats[5]==side.toFloat() && scene.floats[6]==p[9].toFloat() &&
                    scene.floats[8]==0f && scene.floats[15]==if(front)15f else 14f)
            }
            for((i,v) in listOf(3 to 6,4 to 0,5 to p[5]+1,6 to p[6]-1,7 to 240,8 to -1,
                    9 to (if(stage==5)999 else 1000),11 to 2))
                check(Chandelier.read(p.copyOf().apply { this[i]=v })==null)
        }
        scene.clear()
        val reef=checkNotNull(Chandelier.read(copper.copyOf().apply { this[8]=3 }))
        reef.draw(scene,300f,300f,41.5,14.0,24f,true)
        check(scene.count==1 && scene.floats[5]==3f && scene.floats[15]==9f)
        scene.clear()
        cap.draw(scene,300f,300f,41.5,50.0,24f,true)
        check(scene.count==0)
        for(mode in 0..1) {
            val dark=copper.copyOf().apply { this[3]=mode;fill(0,4,7) }
            checkNotNull(Chandelier.read(dark)).draw(scene,300f,300f,41.5,14.0,24f,false)
            check(scene.count==1 && scene.floats[4]==mode.toFloat() && scene.floats[8]==0f &&
                scene.floats[6]==0f && scene.floats[9]==0f && scene.floats[10]==0f)
            scene.clear()
        }
        for((slot,value) in listOf(0 to 0,3 to 0,3 to 1,4 to 0,4 to 4,5 to 40,5 to 36,6 to 17,7 to 240,8 to 4,8 to -1))
            check(Chandelier.read(copper.copyOf().apply { this[slot]=value })==null)
        check(Chandelier.read(copper.copyOf(27))==null)
        check(Chandelier.read(copper.copyOf().apply { this[1]=Int.MIN_VALUE;this[5]=Int.MAX_VALUE-2 })==null)
        bird.draw(scene,300f,300f,-19.5,-13.0,24f,false)
        check(scene.count==1 && scene.flags[0]==8 && scene.floats[0]==300f &&
            scene.floats[1]==300f && scene.floats[3]==239f && scene.floats[4]==1f &&
            scene.floats[5]==-1f && scene.floats[8]==0f && scene.floats[15]==4f)
        bird.draw(scene,300f,300f,-19.5,-13.0,24f,true)
        check(scene.count==1 && scene.dropped==0)
        scene.clear()
        bird.draw(scene,300f,300f,-999.0,-13.0,24f,true)
        check(scene.count==0)
        val air=wing(5,0).apply { this[2]=0;this[3]=0;this[7]=-64;this[8]=-16;this[9]=-1 }
        val plume=checkNotNull(Nightjar.read(air))
        check(flight(plume)==ReliquaryCue.NONE)
        plume.draw(scene,300f,300f,-63.5,-16.0,24f,true)
        check(scene.count==1 && scene.flags[0]==8 && scene.floats[15]==5f)
        val kiln=checkNotNull(Nightjar.read(air.copyOf().apply { this[20]=1 }))
        scene.clear()
        kiln.draw(scene,300f,300f,-63.5,-16.0,24f,false)
        check(scene.count==1 && scene.floats[15]==7f && scene.floats[4]==0f &&
            scene.floats[5]==-1f && scene.floats[8]==0f && scene.dropped==0)
        check(Nightjar.read(air.copyOf().apply { this[20]=2 })==null)
        check(Nightjar.read(wing(0,1).apply { this[20]=1 })==null)
        air[10]=1
        check(Nightjar.read(air)==null)
        val soaring=checkNotNull(Nightjar.read(wing(1,2).apply { this[7]=-20;this[8]=-9;this[9]=1;this[10]=1 }))
        val both=LumenQuadBatch(3,1)
        soaring.draw(both,300f,300f,-19.5,-13.0,24f,true)
        check(both.count==2 && both.floats[15]==5f && both.floats[4]==1f && both.floats[31]==4f)
        scene.clear()
        soaring.draw(scene,300f,300f,-19.5,-13.0,24f,true)
        check(scene.count==1 && scene.floats[15]==4f && scene.dropped==0)
        val riding=checkNotNull(Nightjar.read(wing(1,2).apply {
            this[7]=-20;this[8]=-9;this[9]=1;this[10]=1;this[20]=1
        }))
        both.clear()
        riding.draw(both,300f,300f,-19.5,-13.0,24f,true)
        check(both.count==2 && both.floats[15]==7f && both.floats[4]==1f &&
            both.floats[5]==1f && both.floats[8]==1f && both.floats[31]==4f)
        scene.clear()
        riding.draw(scene,300f,300f,-19.5,-13.0,24f,false)
        check(scene.count==1 && scene.floats[15]==4f && scene.dropped==0)
        val chimes=NightSound.Listener()
        fun cleared(side:Int)=checkNotNull(Nightjar.read(wing(1,2).apply {
            this[7]=-20;this[8]=-9;this[9]=side;this[19]=side;this[20]=1
        }))
        fun bell(tick:Long,was:Nightjar?,next:Nightjar,hunt:Boolean=false)=
            chimes.observe(11,tick,-19.5,-13.0,null,
                if(hunt)quiet.copyOf().apply { this[14]=1 } else quiet,next,was)
        val right=cleared(1)
        check(bell(0,null,right)==null && bell(31,null,right)==null)
        val east=checkNotNull(bell(32,riding,right))
        check(east.id==EidolithNativeRuntime.SOUND_BELL && east.dx>0 && east.gain<.4f)
        check(bell(33,riding,right)==null && bell(65,right,right)==null)
        check(bell(66,riding,right,true)==null && bell(67,bird,cleared(-1))?.dx==-2f)
        check(bell(1,riding,right)==null)
        val talon=wing(4,1).apply {
            this[11]=2;this[12]=17;this[13]=-1248;this[14]=-832;this[15]=-1
        }
        scene.clear()
        checkNotNull(Nightjar.read(talon)).draw(scene,300f,300f,-19.5,-13.0,24f,false)
        check(scene.count==1 && scene.floats[15]==6f && scene.floats[4]==1f &&
            scene.floats[5]==-1f && scene.floats[3]==17f && scene.floats[8]==0f && scene.dropped==0)
        // Combat feedback is spatial, single-shot and independent of the
        // quiet wildlife call timer. Do not replay on session changes.
        val flash=checkNotNull(Nightjar.read(talon.copyOf().apply { this[12]=1 }))
        val fx=NightSound.Listener()
        fun response(sid:Long,tick:Long,b:Nightjar?)=
            fx.observe(sid,tick,-18.5,-14.0,quiet,quiet,b,null)
        check(response(9,0,null)==null && response(9,22,bird)==null)
        val ring=checkNotNull(response(9,23,flash))
        check(ring.id==EidolithNativeRuntime.SOUND_ECHO && ring.dx== -1f && ring.dy==1f)
        check(response(9,24,flash)==null && response(10,30,flash)==null)
        check(response(10,31,flash)==null && response(10,60,Nightjar.read(talon))==null)
        check(flash.interruption(Double.NaN,0.0)==null && flash.interruption(20.0,0.0)==null)
        // Reopening the wings during a hit flash must preserve the Fold cue.
        talon[1]=1
        talon[6]=2
        check(flight(Nightjar.read(talon))==ReliquaryCue.FOLD)
        talon[11]=1
        check(Nightjar.read(talon)==null)
        talon[11]=2
        talon[12]=18
        check(Nightjar.read(talon)==null)
        val window=HorizonWindow()
        var reads=0
        fun sample(page:IntArray,tick:Long,row:Int,epoch:Long=1,ground:Boolean=true,
                   col:Int=301,session:Long=7,ok:Boolean=true)=
            window.sample(session,tick,col,epoch,page[24],ground,row) {
                reads++
                page.copyInto(it)
                ok
            }
        // No disclosure at the mouth or in the approach. Outside the
        // shaft ordinary vertical motion still reuses the 6-tick sample.
        val dry=landing.copyOf().apply { this[27]=0 }
        val far=sample(dry,1,40,col=296)
        check(sample(dry,2,41,col=296)===far && reads==1)
        check(cue(sample(dry,3,48),unseen)==ReliquaryCue.NONE)
        val empty=sample(landing,4,49)
        check(cue(empty,unseen)==ReliquaryCue.STONE)
        // Both real stone payments advance the terrain revision, but
        // the room publishes exactly the same local brackets until WAY1.
        check(sample(landing,5,52,2)===empty && sample(landing,6,52,3)===empty)
        check(empty.all { !it.lift && !it.ascending && !it.counterweights })
        val local=empty.single { it.slot==1 }
        check(!local.known && local.windingFloor==52 && local.forPage(false).windingFloor==null)
        check("chapel" !in local.account() && "Lift" !in local.account())
        check(cue(sample(dry,7,56,3),unseen)==ReliquaryCue.NONE)

        val dark=lamps.copyOf().apply { this[27]=weights;this[2]=0 }
        val paid=sample(dark,8,76,4)
        check(cue(paid,inside)==ReliquaryCue.LAMPS)
        check("gold brackets" in paid.single { it.slot==1 }.account())
        val unweighted=sample(lamps.copyOf().apply { this[27]=0 },9,76,5)
        check(cue(unweighted,inside)==ReliquaryCue.WEIGHTS)
        val lit=sample(lamps,10,76,6)
        check(cue(lit,inside)==ReliquaryCue.LIFT && cue(lit,unseen)==ReliquaryCue.NONE)
        check(lit.filter { it.lift || it.counterweights }.single().account().contains("60 health"))
        check(lit.none { it.home || it.guarded || it.linked })
        check(cue(lit,inside,panel(mount=true))==ReliquaryCue.NONE)
        check(cue(lit,inside,panel(hook=true))==ReliquaryCue.NONE)
        check(cue(lit,inside,panel(down=true))==ReliquaryCue.NONE)
        check(cue(lit,inside,hunt=true)==ReliquaryCue.NONE && cue(lit,inside,dodge=true)==ReliquaryCue.NONE)
        val beside=lamps.copyOf().apply { this[25]=3;this[26]=0 }
        val offCenter=HorizonWindow().sample(9,10,302,6,3,true,76) { beside.copyInto(it);true }
        check(cue(offCenter,inside)==ReliquaryCue.NONE)
        val buried=landing.copyOf().apply { this[6]=-301;this[7]=-70;this[27]=(16384-24) shl 16 }
        val negative=HorizonWindow().sample(10,3,-301,5,1,true,-24) { buried.copyInto(it);true }
        check(negative.single { it.slot==1 }.windingFloor==-24 && cue(negative,unseen)==ReliquaryCue.STONE)
        val up=lamps.copyOf().apply { this[27]=ride }
        check(cue(sample(up,11,76,6,false),inside)==ReliquaryCue.BRAKE)
        val high=sample(rising,80,52,6,false)
        check(cue(high,outside)==ReliquaryCue.BRAKE)
        check(high.single { it.slot==1 }.forPage(false).run {
            !ascending && !lift && !counterweights && windingFloor==null
        })
        // Brake, release and resume without a change of column, tile or stock.
        val idle=rising.copyOf().apply { this[27]=this[27] and 4096.inv() }
        check(cue(sample(idle,81,52,6,false),outside)==ReliquaryCue.LIFT)
        check(cue(sample(rising,82,52,6,false),outside)==ReliquaryCue.BRAKE)
        check(cue(sample(rising,83,52,6,false,ok=false),outside)==ReliquaryCue.NONE)
        check(cue(sample(rising,84,52,6,false),outside)==ReliquaryCue.BRAKE)
        check(cue(sample(lamps,200,6,6,false),outside)==ReliquaryCue.NONE)
        check(cue(sample(lamps,201,6,6,true),outside)==ReliquaryCue.NONE)
        check(cue(sample(dry,1,76,session=8),inside)==ReliquaryCue.NONE)
        check(ReliquaryCue.read(null,false)==ReliquaryCue.NONE)
        // Reject unsupported flags, a motor without both payments,
        // an old frame outside the room, or an undisclosed paid site.
        fun rejected(page:IntArray,row:Int=76)=check(HorizonWindow().sample(1,1,301,0,page[24],true,row) {
            page.copyInto(it);true
        }.isEmpty())
        for(f in intArrayOf(2048,4096,4096 or weights,16384,32768,Int.MIN_VALUE))
            rejected(lamps.copyOf().apply { this[27]=f })
        rejected(lamps.copyOf().apply { this[2]=0 })
        rejected(lamps.copyOf().apply { this[24]=1 })
        rejected(landing)
        println("RELIQUARY_CUE_PASS local stone brackets, paid lift, midair brake and resume, stale clearing")
    }
}
