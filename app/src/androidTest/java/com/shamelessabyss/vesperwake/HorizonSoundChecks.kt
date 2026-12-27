// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.AudioSettings
import com.shamelessabyss.vesperwake.core.GlassCue

/** Replay the normal HZN1, GAT1, TRL1 and WLD1 readers without opening an audio device. */
internal object HorizonSoundChecks {
    @JvmStatic fun main(args:Array<String>)=verify()

    private fun report(vararg marks:HorizonMark,sid:Long=72,region:Int=3,
                       hunt:Int=0,intent:Int=0,hp:Int=80,opening:Boolean=false,sites:SiteSurvey?=null,
                       guarding:Int=0,forest:IntArray=IntArray(0)):WaterRoad {
        val trail=IntArray(28).apply { this[10]=region; this[27]=0x54524c31 }
        val wild=IntArray(28).apply {
            this[0]=0x574c4431; this[5]=intent; this[14]=hunt
            if(opening)this[26]=90
        }
        val roots=IntArray(28).apply { this[0]=RootsPanel.QUERY; this[7]=hp }
        return WaterRoad(trail,sid,wild,RootsPanel(0,roots,forest,IntArray(0),guarding=guarding),
            sites=sites,landmarks=marks.toList())
    }

    private fun chapel(patrol:LeviathanScene) {
        val room=NightHeading("Honey Saint",'2',301,76,0)
        val sites=SiteSurvey(2,room,listOf(room))
        val seal=HorizonMark(1,301,6,3,true,true,0)
        fun visit(mark:HorizonMark=seal,sid:Long=72,hunt:Int=0,survey:SiteSurvey?=sites)=
            report(mark,sid=sid,hunt=hunt,region=12,sites=survey)
        val quiet=visit()
        val single=visit(seal.copy(restored=false))
        val ears=HorizonSound()
        fun play(t:Long,r:WaterRoad=quiet,x:Double=300.5,y:Double=75.28,scene:LeviathanScene?=null)=
            ears.approach(r,t,x,y,scene)
        check(play(0,single)==null && play(60,single)==null)
        check(play(66)==null && play(84)==null)
        val tone=checkNotNull(play(90))
        check(tone.nativeId==EidolithNativeRuntime.SOUND_BELL && tone.dx==1f && tone.dy<0f)
        check(tone.weights(1f).right>tone.weights(1f).left)
        check(tone.gain(AudioSettings(ambience=0))==0f)
        check(play(96,single)==null && play(102)==null && play(126)==null)
        check(play(1400)==null) // No backlog for standing still.
        check(play(1406,single)==null && play(1412)==null && play(1436,x=302.5)?.dx==-1f)
        check(play(1442,single)==null && play(3000)==null && play(3006,scene=patrol)==null)
        check(play(3024)==null && play(3054)==null) // Patrol consumed the arrival.
        for(bad in listOf(visit(survey=null),visit(hunt=1),visit(seal.copy(known=false)),
            visit(seal.copy(x=300)),visit(seal.copy(y=77)),visit(seal.copy(slot=5)))){
            check(play(0,bad)==null && play(60,bad)==null && play(90,bad)==null)
        }
        check(play(0)==null && play(6)==null && play(90)==null) // Discard after a stall.
        check(play(96,y=6.0)==null && play(102,x=328.0)==null)
        check(play(108)==null && play(132)!=null)
        check(play(138,visit(sid=92))==null && play(144,visit(sid=92))==null)
        check(play(168,visit(sid=92))!=null)
        val above=listOf(Gatehouse(304,76,-1,0,2,511,0,3))
        val both=HorizonSound()
        check(both.approach(quiet,0,320.5,75.28,null)==null)
        check(both.approach(quiet,60,301.5,75.28,null,above)==null)
        check(both.approach(quiet,84,301.5,75.28,null,above)?.fallback==GlassCue.ARCH)
    }

    private fun gatehouse(patrol:LeviathanScene) {
        // Tiny -150, Wayfire 91, keeper under the eaves at x=88.
        fun rooms(fitted:Int=511,faults:Int=0,service:Int=2):List<Gatehouse> {
            val p=IntArray(28)
            intArrayOf(0x47415431,1,91,-2,-1,0,2,fitted,faults,service).copyInto(p)
            return Gatehouse.read(p,listOf(Wayfire(91,-2,0,2))).also { check(it.size==1) }
        }
        val ready=rooms()
        val broken=rooms(fitted=383,service=1)
        val quiet=report()
        val ears=HorizonSound()
        fun play(t:Long,x:Double=84.5,r:WaterRoad=quiet,g:List<Gatehouse> = ready,
                 scene:LeviathanScene?=null,y:Double= -2.72)=ears.approach(r,t,x,y,scene,g)
        check(play(0,73.5)==null && play(60,83.5)==null)
        val hello=checkNotNull(play(66))
        check(hello.nativeId==EidolithNativeRuntime.SOUND_ECHO && hello.fallback==GlassCue.HOME_TONE)
        check(hello.dx==4f && hello.dy in -0.79f..-0.77f && hello.level in 0.1f..0.25f)
        check(hello.weights(1f).right>hello.weights(1f).left)
        check(hello.gain(AudioSettings(ambience=0))==0f)
        check(play(72,88.5,g=rooms(service=3))==null)
        check(play(1500,g=broken)==null && play(1506,g=emptyList())==null)
        check(play(1512,95.5)==null && play(1518)==null)
        check(play(1524,96.5)==null)
        val west=checkNotNull(play(1530,92.5))
        check(west.dx== -4f && west.weights(1f).left>west.weights(1f).right)
        check(play(1536,98.5)==null && play(2040)==null && play(3000)==null)
        // A missing page, unfinished room or intervening combat must not
        // queue a greeting once the listener has crossed the threshold.
        for(g in listOf(broken,rooms(faults=2,service=1),rooms(service=4))) {
            check(play(0,73.5)==null && play(60,g=g)==null && play(1800)==null)
        }
        for(r in listOf(report(hp=0),report(hunt=1),report(intent=9),report(opening=true),
            report(guarding=1),report(region=12))) {
            check(play(0,73.5)==null && play(60,r=r)==null && play(1800)==null)
        }
        check(play(0,73.5)==null && play(60,scene=patrol)==null && play(1800)==null)
        check(play(0,73.5)==null && play(60,73.5,report(intent=8))==null)
        check(play(90)==null && play(1800)==null)
        check(play(0,88.5)==null && play(60,88.5)==null) // reopen inside
        check(play(0,73.5)==null && play(60,y=1.0)==null)
        val bell=report(HorizonMark(5,82,-2,3,true,true,0))
        check(play(0,73.5)==null && play(60,r=bell)?.fallback==GlassCue.ARCH)
        check(play(1800)==null)
        check(play(0,73.5)==null && play(60,79.5,bell)?.fallback==GlassCue.ARCH)
        check(play(102)==null && play(1800)==null) // shared cooldown
    }

    private fun hearthward(patrol:LeviathanScene) {
        // Tiny −150 stone watch. Replay the FIR1/GAT1 change from Camp 218
        // at (88, −2), then approach the reopened keep from either side.
        fun read(home:Int,service:Int=3,hand:Int= -1):List<Gatehouse> {
            val watch=88-3*hand
            val fires=IntArray(28)
            intArrayOf(0x46495231,1,0,3,38,-9,2,0,45,0,watch,-2,0,2,35,1,152,-3,0,0,35,0).copyInto(fires)
            val gates=IntArray(28)
            intArrayOf(0x47415431,1,watch,-2,hand,0,2,if(service==1)383 else 511,0,service).copyInto(gates)
            gates[26]=home
            return checkNotNull(WayfirePage.decode(fires,gates)).rooms
        }
        val visitor=read(0)
        val home=read(1)
        val approach=read(1,2)
        val quiet=report()
        val ears=HorizonSound()
        fun play(t:Long,g:List<Gatehouse> = home,x:Double=88.5,r:WaterRoad=quiet,
                 scene:LeviathanScene?=null)=ears.approach(r,t,x,-2.72,scene,g)
        // Rust replay of gather → patrol → nine ARC1 jobs → Camp 218.
        // Only GAT1[26] changes at tick 898. Round-trip the save at 922.
        val reopened=report(sid=73)
        fun step(t:Long,g:List<Gatehouse>,x:Double=88.53,y:Double= -2.721)=
            ears.approach(if(t>922)reopened else quiet,t,x,y,null,g)
        check(step(832,visitor)==null && step(892,visitor)==null)
        check(step(898,home)==null && step(916,home)==null)
        check(step(922,home)?.dx== -1.4675f)
        check(step(928,home)==null && step(988,home)==null)
        check(step(2208,approach,96.5,-1.722)==null && step(2238,approach,94.41,-3.7215)==null)
        check(step(2250,approach,93.09,-3.3435)==null)
        check(step(2256,approach,92.43,-2.7225)?.dx== -5.3675f)

        check(play(0,read(0,2),78.5)==null)
        check(play(60,read(0,2),84.5)?.fallback==GlassCue.HOME_TONE)
        check(play(96,visitor)==null && play(102)==null && play(120)==null)
        val earned=checkNotNull(play(126))
        check(earned.nativeId==EidolithNativeRuntime.SOUND_WAY_YOU_MADE && earned.fallback==GlassCue.WAY_YOU_MADE)
        check(earned.dx== -23f/16 && earned.dy== -2.655f && earned.weights(1f).left>earned.weights(1f).right)
        check(earned.gain(AudioSettings(ambience=0))==0f)
        check(play(126)==null && play(132,visitor)==null && play(138)==null && play(162)==null)
        check(play(500,approach,78.5)==null && play(524,approach,84.5)==null)
        check(play(1500)==null && play(1506,approach,96.5)==null)
        val returned=checkNotNull(play(1536,approach,92.5))
        check(returned.nativeId==EidolithNativeRuntime.SOUND_BELL && returned.fallback==GlassCue.ARCH)
        check(returned.dx== -4f-23f/16 && returned.level<earned.level)
        check(play(1542,emptyList())==null && play(1548)==null && play(3000)==null)
        check(play(3006,approach,80.5)==null && play(3036,approach,84.5)?.dx==4f-23f/16)
        // A cold room, a repaired wall, a lost page, unsafe service or a
        // resumed session must never turn a saved banner into a new grant.
        for(g in listOf(home,read(0,1),read(1,4),read(2),read(0,hand=1),emptyList())) {
            check(play(0,g)==null && play(60,g)==null && play(66)==null && play(90)==null)
        }
        check(play(0,visitor)==null && play(60,visitor)==null && play(66)==null)
        check(play(72,r=report(sid=73))==null && play(138,r=report(sid=73))==null)
        for(i in 0..5) {
            check(play(0,visitor)==null && play(60,visitor)==null && play(66)==null)
            check(when(i) {
                0 -> play(72,r=report(hunt=1))
                1 -> play(72,scene=patrol)
                2 -> play(72,read(1,4))
                3 -> play(72,emptyList())
                4 -> play(72,approach,92.5)
                else -> play(108) // lost presentation continuity
            }==null)
            check(play(if(i==5)114 else 90)==null && play(144)==null && play(540)==null)
        }
        // Never override an unrelated landmark, even beside the counter.
        val bell=report(HorizonMark(5,91,-2,3,true,true,0))
        check(play(0,visitor)==null && play(60,visitor,r=bell)?.fallback==GlassCue.ARCH)
        check(play(66)==null && play(90)==null && play(400)==null)
        val east=read(1,hand=1)
        check(play(0,read(0,hand=1))==null && play(60,read(0,hand=1))==null)
        check(play(66,east)==null && play(90,east)?.dx==23f/16)
        check(play(1344,read(0,hand=1))==null && play(1350,east)==null && play(1374,east)==null) // same visit
    }

    private fun moonfir(patrol:LeviathanScene) {
        // Tiny 21 and 29. From spawn harvest, sell, buy a lamp, walk to
        // the Grove and place it. The RRT1 fall poses are six ticks apart.
        for(east in listOf(true,false)) {
            val lamp=if(east)867L else 1396L
            val frame=if(east)intArrayOf(0x485a4e31,193,1,6815747,-22,-9,0,0,0,0,0,0,0,0,0,0,-149,-19,38,-2,0,0,1,1,1,64,1,0)
                else intArrayOf(0x485a4e31,129,1,10485766,163,2,0,0,0,0,0,0,0,0,0,0,0,0,45,1,0,0,0,1,1,128,1,0)
            val site=HorizonWindow().sample(72,lamp,frame[4],1,1) { frame.copyInto(it);true }.first()
            val dir=if(east)1 else -1
            val hero=if(east)-19.51 else 161.5
            val outer=if(east)4049 else 54498
            val inner=if(east)23641 else 49532
            val ears=HorizonSound()
            fun play(t:Long,stage:Int,phase:Int=dir,hand:Int=dir,id:Int=outer,
                     mark:HorizonMark=site,ground:Int=site.y,px:Double=hero,sid:Long=72,
                     scene:LeviathanScene?=null,hunt:Int=0):HorizonSound.Cue? {
                val forest=IntArray(84)
                val root=site.x+3*hand
                // Strip origin can shift by four columns mid-fall.
                val offset=(Math.floorMod(root,4)+if(phase==dir)4 else 0)*7
                intArrayOf(root,ground,stage,13,if(stage==2)1 else 0,phase,id).copyInto(forest,offset)
                return ears.approach(report(mark,sid=sid,hunt=hunt,forest=forest),lamp+t,
                    px,if(east)-9.72 else 1.277,scene)
            }
            fun arrive() {
                check(play(-72,2,mark=site.copy(restored=false))==null)
                check(play(0,2)?.fallback==GlassCue.LAMP_SETTLE)
                check(play(42,2)==null)
            }
            arrive()
            for(i in 0..3)check(play(48L+6*i,4,(1+6*i)*dir)==null)
            val brush=checkNotNull(play(72,5))
            check(brush.nativeId==NightSound.tread(GlassCue.STEP_MOSS) && brush.fallback==GlassCue.STEP_MOSS)
            check(brush.dx*dir in .99f..1.02f && brush.dy< -5f)
            check((brush.weights(1f).right>brush.weights(1f).left)==east)
            check(brush.gain(AudioSettings(sfx=0))==0f && brush.gain(AudioSettings(ambience=0))==0f)
            check(play(72,5)==null && play(78,6)==null)
            check(play(300,2)==null && play(312,4)==null && play(330,5)==null)
            check(play(1500,5)==null)
            // The far stem leans back towards the bridge on both seeds.
            val flank=if(east)-25.5 else 167.5
            fun far(t:Long,stage:Int,phase:Int=dir)=play(t,stage,phase,-dir,inner,px=flank)
            check(far(1512,2)==null && far(1518,4,7*dir)==null && far(1530,4,19*dir)==null)
            val knock=checkNotNull(far(1536,5))
            check(knock.nativeId==EidolithNativeRuntime.SOUND_LANDING && knock.fallback==GlassCue.LAND)
            check(knock.dx==1.5f*dir && knock.dy>brush.dy && knock.level>brush.level)

            // Missing, covered, blocked or interrupted trees cannot leave a
            // deferred contact. A load in the middle of a fall starts silent.
            for(i in 0..8) {
                arrive()
                check(when(i) {
                    0 -> play(54,4,id=outer+1)
                    1 -> play(54,4,ground=site.y+1)
                    2 -> play(54,4,mark=site.copy(restored=false))
                    3 -> play(54,4,scene=patrol)
                    4 -> play(54,4,hunt=2)
                    5 -> play(54,5)
                    6 -> play(54,4,sid=88)
                    7 -> play(54,4,21*dir)
                    else -> play(54,4)
                }==null)
                val resumed=if(i==6)88L else 72L
                check(play(if(i==8)84 else 72,5,sid=resumed)==null) { "Unexpected contact for interruption $i" }
                // Reopening still admits its one ordinary lamp greeting.
                val late=play(1500,5,sid=resumed)
                check(if(i==6)late?.fallback==GlassCue.LAMP_SETTLE else late==null) { "Late cue for interruption $i, $late" }
            }
        }
    }

    private fun skyBells(patrol:LeviathanScene) {
        // Seed 52 shelf coordinates and travel times from BelfryJourney.
        val columns=intArrayOf(20,17,25,13,26,15)
        val rows=intArrayOf(-7,-26,-54,-83,-111,-140)
        val times=longArrayOf(584,742,930,1121,1309,1479)
        fun ring(i:Int,dx:Int=0,dy:Int=0,base:WaterRoad=report(),intact:Boolean=true,
                 tier:Int=i,kind:Int=1):WaterRoad {
            val f=IntArray(28)
            f[0]=if(i==5 || dx!=0)60 else if(dy<0)69 else 64
            f[2]=kind; f[3]=columns[i]; f[4]=rows[i]
            f[7]=if(i<5)1 else 0
            f[8]=dx; f[9]=dy; f[10]=15+i
            f[13]=if(intact)1 else 0
            f[20]=if(i>0)0x534b03 else 0x534b02
            f[21]=columns[minOf(i+1,5)]; f[22]=rows[minOf(i+1,5)]
            f[24]=tier; f[27]=0x54524c31
            return WaterRoad(f,base.session,base.wild,base.scenery)
        }
        val ears=HorizonSound()
        fun hear(t:Long,i:Int,dx:Int=0,dy:Int=0,r:WaterRoad=ring(i,dx,dy),
                 scene:LeviathanScene?=null,feet:Boolean=true)=
            ears.approach(r,t,columns[i]+.5-dx,rows[i]-.72+dy,scene,grounded=feet)
        fun fly(i:Int,start:Long=times[i]):Long {
            val finish=start+times[i+1]-times[i]
            check(hear(start,i)==null)
            for(t in start+12 until finish-8 step 12) {
                check(hear(t,i,dy=-10,feet=false)==null)
            }
            // The current ring reverses during the crossing. A silhouette,
            // foot-row match or change of bearing is not a landing.
            check(hear(finish-6,i+1,dx=2,feet=false)==null)
            check(hear(finish-3,i,dy=rows[i+1]-rows[i],feet=false)==null)
            return finish
        }
        check(hear(fly(0),1)==null) // No tier at the ground vane.
        val east=checkNotNull(hear(fly(1),2,2))
        check(east.nativeId==EidolithNativeRuntime.SOUND_BELL && east.fallback==GlassCue.ARCH)
        check(east.level in .1f.. .25f && east.dx==2f && east.dy in -1.79f..-1.77f)
        check(east.weights(1f).right>east.weights(1f).left && east.gain(AudioSettings(ambience=0))==0f)
        check(hear(times[2],2,-2)==null && hear(fly(2),3)==null) // Shared voice cooldown.
        check(hear(fly(3),4,-1)?.dx==-1f)
        check(hear(fly(4),5)==null && hear(3000,5)==null) // No queued payment or delayed voice.
        check(hear(0,5)==null && hear(60,5)==null) // Cold summit.
        val top=checkNotNull(hear(fly(4),5,-2))
        check(top.dx==-2f && top.weights(1f).left>top.weights(1f).right)
        check(hear(fly(4,1800),5)==null) // Same destination under 1200 ticks.
        check(hear(fly(4,3000),5)!=null)
        for(bad in listOf(ring(2,intact=false),ring(2,dx=3),ring(2,dy=1),ring(2,kind=3),
            ring(2,tier=6),ring(2,tier=0),ring(2,tier=3),ring(2,base=report(hunt=1)),
            ring(2,base=report(guarding=1)),ring(2,base=report(sid=73)))) {
            check(hear(fly(1),2,r=bad)==null && hear(2500,2)==null)
        }
        check(hear(fly(1),2,scene=patrol)==null && hear(1500,2)==null)
        val end=fly(1)
        check(hear(end-1,2,scene=patrol,feet=false)==null && hear(end,2)==null)
        check(hear(fly(1)+60,2)==null) // Lost presentation continuity.
        check(hear(fly(1),2,dx=3,r=ring(2))==null) // Stale packet vs player.
        check(hear(fly(1),2,dy=1,r=ring(2))==null)
    }

    fun verify() {
        verifyPitHoist()
        WindingHouseChecks.verify()
        val frame=IntArray(28).apply {
            this[0]=HorizonWindow.MAGIC
            this[1]=1 shl 6
            this[16]=-5; this[17]=4
            this[25]=this[1]
        }
        val vane=HorizonWindow().sample(72,0L,0,0L,0) { frame.copyInto(it);true }.single()
        val road=report(vane)
        val ear=HorizonSound()
        fun hear(tick:Long,x:Double=.5,r:WaterRoad=road,y:Double=3.5,scene:LeviathanScene?=null)=
            ear.approach(r,tick,x,y,scene)
        check(hear(0)==null && hear(54)==null)
        val west=checkNotNull(hear(60))
        check(west.dx==-5f && west.dy==-2f && west.nativeId==EidolithNativeRuntime.SOUND_BELL)
        val mix=AudioSettings()
        val level=west.gain(mix)
        val pan=west.weights(level)
        check(pan.left>pan.right && pan.left<=level && level<.3f)
        check(west.gain(mix.copy(music=0,creatures=0))==level)
        for(mute in listOf(mix.copy(enabled=false),mix.copy(master=0),mix.copy(ambience=0),mix.copy(sfx=0)))
            check(west.gain(mute)==0f)
        // A repeated frame, crossing the marker, and grazing the edge of the
        // audible radius cannot retrigger it. Exit 13 tiles to rearm.
        repeat(1801) { check(hear(60L+it,if(it%12==0)5.0 else -7.5)==null) }
        check(hear(1866,12.0)==null)
        val east=checkNotNull(hear(1872,-9.5,report(vane.copy(restored=true))))
        check(east.dx==5f && east.weights(level).right>0f && east.level>west.level)
        check(hear(1878,12.0)==null && hear(2184)==null) // same-site cooldown
        check(hear(3800)==null) // no delayed replay while inside
        check(hear(3806,r=report(vane,sid=73))==null)
        check(hear(3866,r=report(vane,sid=73))!=null)
        check(hear(2,r=report(vane,sid=73))==null)
        check(hear(62,r=report(vane,sid=73))!=null)

        val refuge=vane.copy(slot=0,known=true,restored=true,socket=1)
        fun arrival(r:WaterRoad,scene:LeviathanScene?=null):HorizonSound.Cue? {
            val listener=HorizonSound()
            check(listener.approach(r,1,.5,3.5,scene)==null)
            return listener.approach(r,61,.5,3.5,scene)
        }
        val lamp=checkNotNull(arrival(report(refuge)))
        check(lamp.dx==-3f && lamp.dy==-3f && lamp.fallback==GlassCue.LAMP_SETTLE)
        check(arrival(report(refuge.copy(socket=-1)))?.dx==-7f)
        check(arrival(report(refuge.copy(known=false)))==null)
        check(arrival(report(refuge.copy(restored=false)))==null)
        check(arrival(report(refuge.copy(socket=0)))==null)
        check(arrival(report(vane.copy(slot=2,restored=true)))==null)
        check(arrival(report(vane.copy(slot=8)))?.fallback==GlassCue.LUMEN)
        check(arrival(report(vane.copy(slot=5)))?.fallback==GlassCue.ARCH)
        val shaft=vane.copy(slot=7,x=2)
        val pair=report(vane,shaft)
        val listener=HorizonSound()
        check(listener.approach(pair,0,.5,3.5,null)==null)
        check(listener.approach(pair,60,.5,3.5,null)?.fallback==GlassCue.ECHO)
        check(listener.approach(pair,360,.5,3.5,null)==null)
        check(listener.approach(report(),366,.5,3.5,null)==null)
        check(listener.approach(road,372,.5,3.5,null)!=null)
        check(listener.approach(report(shaft),378,.5,3.5,null)==null) // global cooldown
        check(listener.approach(report(shaft),1800,.5,3.5,null)==null)
        for(region in listOf(9,16,21,24))check(arrival(report(vane,region=region))==null)
        check(arrival(report(vane,hp=0))==null && arrival(report(vane,hunt=1))==null)
        check(arrival(report(vane,opening=true))==null && arrival(report(vane,intent=9))==null)
        check(arrival(report(vane.copy(y=20)))==null)
        val lev=IntArray(12).apply {
            this[0]=0x4c455631; this[3]=1; this[8]=5 or (7 shl 16); this[11]=40
        }
        val patrol=checkNotNull(LeviathanScene.decode(lev,lev.size,road.wild!!))
        check(arrival(road,patrol)==null)
        chapel(patrol)
        gatehouse(patrol)
        hearthward(patrol)
        moonfir(patrol)
        skyBells(patrol)
        println("HORIZON_SOUND_PASS approach, pan, recovery, mix, patrol, floor, session and simultaneous sources, hearthward, moonfir")
    }
}
