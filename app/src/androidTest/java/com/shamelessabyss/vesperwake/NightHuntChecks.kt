// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.MobileIntent
import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.core.WorldPoint

internal object NightHuntChecks {
    private fun verifyInputs() {
        val page=IntArray(28)
        fun hunt(phase:Int=1,kind:Int=3,revision:Int=3601,timer:Int=12,
                 boss:Int=1,session:Long=4,ready:Boolean=true):WaterRoad {
            val w=IntArray(28)
            w[0]=0x574c4431
            w[2]=-40
            w[3]=76
            w[10]=revision
            w[11]=boss
            w[14]=phase
            w[15]=timer
            val focus=(kind shl 8) or (if(ready) 4096 else 0)
            return WaterRoad(page,session,w,RootsPanel(0,page,IntArray(0),IntArray(0),focusWord=focus))
        }
        val first=hunt()
        val pin=WorldPoint(10.25,1.75)
        check(huntCastPoint(first.wild,false,null)==WorldPoint(-2.5,4.75))
        check(huntCastPoint(first.wild,true,null)==null)
        check(huntCastPoint(first.wild,false,pin)==pin)
        check(huntCastPoint(hunt(phase=0).wild,false,null)==null)
        for(state in 1..2) {
            for(remaining in 1..24) check(guardCue(state,remaining,0)==remaining)
            for(remaining in listOf(-1,0,25,220)) check(guardCue(state,remaining,0)==0)
            check(guardCue(state,8,1)==0)
        }
        for(state in listOf(0,3,4,5)) check(guardCue(state,6,0)==0)

        val spell=SkillTap(263,18,5,first)
        val block=SkillTap(262,0,5,first)
        val answer=hunt(phase=2,revision=4602,timer=8)
        val opening=hunt(phase=3,kind=7,revision=4603)
        val bloom=SkillTap(263,19,5,opening)
        // Check the gesture before a SkillTap is made from the release frame.
        // Releasing Briar bloom on a new windup must never spend an arrow.
        val held=HookPress(9,5,opening)
        check(!held.admits(first,5) && !HookPress(9,5,first).admits(opening,5))
        check(!held.admits(opening,6) && !HookPress(9,5,hunt(session=6)).admits(first,5))
        val stick=HookPress(9,5,first)
        check(!stick.admits(hunt(ready=false),5) && !HookPress(9,5,hunt(ready=false)).admits(first,5))
        check(!stick.admits(hunt(kind=4),5) && !stick.admits(hunt(boss=2),5))
        check(!stick.admits(hunt(revision=3602),5) && !stick.admits(hunt(phase=2),5))
        val moved=hunt(timer=4).also { it.wild!![2]=100 }
        check(stick.admits(moved,5) && huntCastPoint(moved.wild,false,null)==WorldPoint(6.25,4.75))
        check(HookPress(-1,5,opening).admits(opening,5)) // TalkBack click
        val field=hunt(phase=0,kind=6)
        val hook=HookPress(9,5,field)
        check(hook.admits(hunt(phase=0,kind=6,revision=3603,ready=false),5))
        check(!hook.admits(first,5) && !stick.admits(field,5))
        check(spell.matches(hunt(timer=5)) && !spell.matches(answer))
        check(!spell.matches(hunt(kind=4)) && !spell.matches(hunt(revision=4601)))
        check(!spell.matches(hunt(ready=false)) && !spell.matches(hunt(boss=2)))
        check(!spell.matches(hunt(session=5)) && !spell.matches(opening))
        check(bloom.matches(opening) && !bloom.matches(first))
        check(!SkillTap(263,42,5,hunt(ready=false)).matches(first))
        check(block.matches(first) && block.matches(answer) && !block.matches(opening))
        check(!block.matches(hunt(timer=100,revision=4698)))
        val queue=SkillQueue()
        queue.offer(spell)
        queue.offer(block)
        queue.offer(block)
        val sent=mutableListOf<SkillTap>()
        queue.drain { sent.add(it) }
        check(sent==listOf(block,spell))
        queue.drain { error("replayed input") }
        queue.offer(spell)
        queue.offer(bloom)
        queue.drain { check(it===bloom) }
        queue.offer(block)
        queue.offer(bloom)
        queue.clear()
        queue.drain { error("input survived cancellation") }
        println("HUNT_INPUT_PASS socket and manual aim, live guard, stale returns, simultaneous guard and cast")
    }

    private fun verifyPlate() {
        val w=IntArray(28)
        w[0]=0x574c4431
        w[2]=-40
        w[3]=76
        w[4]=180
        val split=8 or 16
        check(HuntPlate.cue(1,split,null)?.contains("Block or dodge")==true)
        check(HuntPlate.cue(3,split,null)==null)
        check(HuntPlate.cue(3,split or 1,null)?.contains("Strike now")==true)
        check(HuntPlate.cue(3,split or 1,"Briar bloom")?.contains("Briar bloom +40%")==true)
        for(flags in listOf(0,1,8,9,17))check(HuntPlate.cue(3,flags,"Nova")==null)
        val b=LumenQuadBatch(82,reserveForHud=12)
        for(id in 1..10) for(phase in 0..5) for(flags in listOf(0,8,16,24,25,25 or (24 shl 6))) {
            w[5]=flags
            w[11]=id
            w[14]=phase
            b.clear()
            HuntPlate.draw(b,w,80f,60f,32f,-3.5,4.25,reserve=54)
            val visible=flags and split==split && (phase in 1..2 || phase==3 && flags and 1!=0)
            check(b.count==(if(visible)16 else 0) && b.dropped==0 && b.canFitScene(54))
            for(i in 0 until b.count){
                val o=i*16
                val x=b.floats[o]
                val y=b.floats[o+1]
                val x1=b.floats[o+2]
                val y1=b.floats[o+3]
                check(x<x1 && y<y1 && y>=60f && y1<=92f)
                // Aim projects to (112,76). The mark is .36 tiles wide on either side.
                check(x1<=100f || x>=124f)
            }
        }
        w[14]=3
        w[5]=split or 1
        b.clear()
        b.rect(0f,0f,1f,1f,-1)
        HuntPlate.draw(b,w,80f,60f,32f,-3.5,4.25,reserve=54)
        check(b.count==1 && b.attempted==1)
        b.clear()
        w[0]=0
        HuntPlate.draw(b,w,80f,60f,32f,-3.5,4.25)
        check(b.count==0)
    }

    private fun verifyReadout() {
        // Briar Bloom on the Regent immediately after a perfect guard. The
        // socket can be directly above the hero while both notices are live.
        val readout=HuntReadout()
        val b=LumenQuadBatch(90,reserveForHud=20)
        val font=LumenUiAtlas.bake()
        val w=IntArray(28)
        w[0]=0x574c4431
        w[3]=-12
        w[4]=180
        w[11]=1
        var cases=0
        var peak=0
        fun frame(width:Int,height:Int,u:Float,dx:Int,guard:Int,age:Int,amount:Int,kind:Int,flags:Int,expected:String){
            val x=width/2f
            val y=height/2f
            w[2]=dx
            w[14]=if(flags and 24==24)1 else 3
            w[5]=flags or (guard shl 27) or (kind shl 24) or (amount shl 11) or (age shl 6)
            b.clear()
            readout.draw(b,font,w,x,y,u,0.0,0.0)
            check(b.dropped==0 && b.attempted==b.count && b.count<=70)
            var n=0
            for(i in 0 until b.count){
                check(b.flags[i] and LumenQuadBatch.FLAG_CRITICAL==0)
                if(b.flags[i]!=LumenQuadBatch.TEX_UI)continue
                val a=i*16
                val glyph=font.glyph(expected[n++])
                check(b.floats[a+4]==glyph.u0 && b.floats[a+5]==glyph.v0)
                val l=b.floats[a]
                val t=b.floats[a+1]
                val r=b.floats[a+2]
                val d=b.floats[a+3]
                check(l>=0f && r<=width && t>=0f && d<=height && r>l && d>t)
                check(r<=x-2.5f*u || l>=x+2.5f*u)
                val mark=x+dx*u/16
                check(r<=mark-1.2f*u || l>=mark+1.2f*u)
                for(j in 0 until i) if(b.flags[j]==LumenQuadBatch.TEX_UI){
                    val o=j*16
                    check(r<=b.floats[o] || l>=b.floats[o+2] || d<=b.floats[o+1] || t>=b.floats[o+3])
                }
            }
            check(n==expected.length)
            peak=maxOf(peak,b.count)
            cases++
        }
        for(guard in 1..15)for(age in 1..24){
            frame(1040,850,27f,0,guard,age,80,1,32,"PARRY-80CRIT")
            frame(320,520,32f,-16,guard,age,4095,2,24,"EVADE-4095SPLIT")
            frame(640,320,20f,16,guard,age,6,4,0,"BLOCK-6")
            frame(2208,1768,64f,-8,guard,age,126,5,32,"WARD-126CRIT")
        }
        frame(1040,850,27f,0,15,0,0,3,0,"-1")
        frame(1040,850,27f,0,0,24,18,0,24,"-18SPLIT")
        frame(1040,850,27f,0,0,0,80,1,32,"")
        val packed=LumenQuadBatch(73,reserveForHud=20)
        w[5]=(12 shl 27) or (1 shl 24) or (80 shl 11) or (23 shl 6)
        readout.draw(packed,font,w,520f,425f,27f,0.0,0.0)
        check(packed.attempted==0)
        b.clear()
        readout.draw(b,null,w,520f,425f,27f,0.0,0.0)
        check(b.count==18)
        println("HUNT_READOUT_PASS $cases close-range states, complete glyphs, no collisions, peak $peak/70 outside HUD reserve")
    }

    private fun verifyPatrolLock() {
        val wild=IntArray(28).apply { this[0]=0x574c4431 }
        val duel=wild.copyOf().apply { this[11]=4;this[14]=2 }
        fun road(sid:Long=1,life:Int=100,w:IntArray=wild,verb:Int=0)=WaterRoad(
            IntArray(28).apply { this[0]=verb;this[27]=0x54524c31 },sid,w,
            RootsPanel(0,IntArray(28).apply { this[7]=life },IntArray(0),IntArray(0)))
        // Ordinary Tiny v2 seeds 50501 and 1963716225. Thirty neutral ticks,
        // reopen, first strike 258 (95,0). Exact LEV1 pair at ticks +1 and +2.
        val first=intArrayOf(393235,286,474,40,393235,-222,474,40)
        val next=intArrayOf(393235,285,474,40,393235,-221,474,40)
        fun scene(pair:IntArray=first,w:IntArray=wild,shots:Int=0,links:Int=0):LeviathanScene? {
            val wire=intArrayOf(0x4c455631,shots,links,pair.size/4,0,0,0,0)+IntArray(6*shots+3*links)+pair
            return LeviathanScene.decode(wire,wire.size,w)
        }
        val live=road()
        val stride=MobileIntent(moveAxis=.5,moveVerticalAxis=.2)
        val left=stride.copy(aimActive=true,aimX=-1.0)
        fun pick(frame:LeviathanScene?=scene(),prior:PatrolLock?=null,steer:MobileIntent?=null,
                 tick:Long=31,halfWidth:Double=9.0,world:WaterRoad=live,
                 open:(Int,Int)->Boolean={_,row->row<8})=
            PatrolLock.select(world,frame,tick,.5,7.279,halfWidth,7.0,prior,steer,open)
        val east=checkNotNull(pick())
        check(east.point==WorldPoint(286/64.0,474/64.0))
        val west=checkNotNull(pick(steer=left))
        check(west.point==WorldPoint(-222/64.0,474/64.0))
        val held=checkNotNull(pick(scene(next,shots=2,links=3),west,tick=32))
        check(held.point==WorldPoint(-221/64.0,474/64.0))
        check(west.admits(held,32) && !west.admits(east,32) && !west.admits(held,42))
        val idle=checkNotNull(held.aim(live,stride,.5,7.279,false,false))
        check(idle.locked && idle.aimActive && !idle.mineRequested && idle.aimX<0 && idle.moveAxis==.5)
        check(held.aim(live,stride,.5,7.279,false,true)?.mineRequested==true)
        check(held.aim(live,stride,.5,7.279,true,true)==null)
        check(held.aim(live,left,.5,7.279,false,true)==null)
        check(held.aim(road(w=duel),stride,.5,7.279,false,true)==null)
        check(held.aim(road(2),stride,.5,7.279,false,true)==null)
        check(pick(null)==null && pick(scene(first,duel))==null)
        check(pick(halfWidth=3.0)==null && pick(halfWidth=4.0)!=null)
        check(pick(prior=west,tick=30)==null && pick(prior=west,tick=90)==null)
        check(pick(prior=west,world=road(sid=2))==null && pick(world=road(life=0))==null)
        check(pick(world=road(w=duel))==null && pick(world=road(verb=11))==null)
        check(pick(scene(first.copyOf(4)),east)==null) // pair compacted
        check(pick(scene(next.copyOf().apply { this[5]=284 }),east)==null) // ambiguous
        check(pick(scene(next.copyOf().apply { this[1]= -222 }),east)==null)
        check(pick(scene(next.copyOf().apply { this[0]=393237 }),east)==null)
        val injured=checkNotNull(pick(scene(next.copyOf().apply { this[3]=24 }),east,tick=32))
        check(pick(scene(next),injured,tick=33)==null)
        val shove=next.copyOf().apply { this[1]=321;this[3]=30 }
        val pushed=checkNotNull(pick(scene(shove),east,tick=35))
        val drift=shove.copyOf().apply { this[1]+=11 }
        check(pick(scene(drift),pushed,tick=36)!=null)
        check(pick(scene(shove.copyOf().apply { this[3]=40 }),east,tick=35)==null)
        check(pick(scene(shove.copyOf().apply { this[2]-=36 }),east,tick=35)==null)
        check(pick(scene(shove.copyOf().apply { this[5]=258 }),east,tick=35)==null)
        check(pick(scene(drift),pick(scene(shove),pushed,tick=45)!!,tick=46)==null)
        check(pick(prior=west){x,_->x!= -2}==null) // no silent switch
        check(pick(steer=left){x,_->x!= -2}?.point==east.point)
        check(pick { x,_->x==0 }==null)
        val diagonal=scene(intArrayOf(393235,160,352,40))
        check(PatrolLock.select(live,diagonal,1,.5,7.5,4.0,4.0,null,null){_,_->true}!=null)
        check(PatrolLock.select(live,diagonal,1,.5,7.5,4.0,4.0,null,null){x,y->x!=1 || y!=7}==null)
        check(PatrolLock.select(live,diagonal,1,.5,7.5,4.0,4.0,null,null){x,y->x!=0 || y!=6}==null)
        for(state in 0..12)check((pick(scene(intArrayOf((state shl 16) or 19,286,474,40)))!=null)==(state in 4..9))
        for(id in 0..44)check((pick(scene(intArrayOf((7 shl 16) or id,286,474,40)))!=null)==
            (id in 5..43 && id%2==1 && id !in listOf(15,17)))
        for(hp in listOf(-1,0,41))check(pick(scene(intArrayOf(393235,286,474,hp)))==null)
        check(pick(scene(first+next))==null)
        println("PATROL_LOCK_PASS Tiny v2 LEV1 pair, held direction, explicit override, walls, corners, HP, ambiguity, session and hunt handoff")
    }

    private fun verifyCounterlight() {
        val hit=StrikePress()
        check(hit.allows(false,false))
        hit.accepted()
        check(!hit.allows(true,true) && !hit.allows(false,false) && hit.allows(false,true))
        hit.cancel()
        check(!hit.allows(false,true))
        val next=StrikePress()
        check(next.allows(true,false))
        val window=StrikeWindow(101,3,8,45,6)
        check(window.valid(106,3,8,45) && !window.valid(110,3,8,45))
        check(!window.valid(100,3,8,45) && !window.valid(102,4,8,45))
        check(!window.valid(102,3,9,45) && !window.valid(102,3,8,46))
        check(window.waitForRecovery(102,6) && window.waitForRecovery(105,2))
        check(!window.waitForRecovery(106,1) && !window.waitForRecovery(106,0))
        check(!StrikeWindow(101,3,8,45,7).waitForRecovery(102,7))
        fun scene(timers:Int,hunt:Boolean=false):LeviathanScene {
            val a=intArrayOf(0x4c455631,0,0,1,0,timers,0,0,393235,286,474,40)
            val w=IntArray(28).apply {this[0]=0x574c4431;if(hunt){this[11]=1;this[14]=2}}
            return checkNotNull(LeviathanScene.decode(a,a.size,w))
        }
        val clock=3 or (90 shl 8) or (20 shl 16)
        val live=scene(clock)
        val header=intArrayOf(0x4c455631,0,0,0,0,12 shl 16,0,0)
        val wild=IntArray(28).apply { this[0]=0x574c4431 }
        check(LeviathanScene.decode(header,8,wild)?.recovery==12)
        header[5]=2
        check(LeviathanScene.decode(header,8,wild)==null)
        check(live.riposte==90 && live.recovery==20)
        for(empty in listOf(scene(clock,true),scene(3),scene(-1))) {
            check(empty.riposte==0 && empty.recovery==0)
        }
        val crowded=LumenQuadBatch(23,reserveForHud=12)
        live.counterMark(crowded,100f,100f,28f)
        check(crowded.count==0)
        val b=LumenQuadBatch(24,reserveForHud=12)
        live.counterMark(b,100f,100f,28f)
        check(b.count==11)
        scene(1).counterMark(b,100f,100f,28f)
        check(b.count==11)
        println("COUNTERLIGHT_PASS single press, fast release, bounded recovery, stale state rejection, field rim and 11-quads")
    }

    private fun verifyWayfires() {
        val sample=IntArray(28)
        intArrayOf(0x46495231,0,0,2,-31,5,1,0,55,1,44,12,2,0,45,0).copyInto(sample)
        val reader=WayfireReader()
        var calls=0
        fun read(sid:Long,tick:Long,edit:Long=0L)=reader.sample(sid,tick,edit) {
            calls++;sample.copyInto(it);true
        }
        val first=checkNotNull(read(6,10))
        check(first.hint(true)?.contains("55 copper")==true && first.receipt==null)
        check(read(6,15)===first && calls==1)
        check(read(6,16)===first && calls==2)
        sample[7]=1
        val active=checkNotNull(read(6,17,1))
        check(active.hint(true)?.contains("patrol")==true && first.sites[0].stage==0)
        sample[7]=2;sample[1]=1;sample[2]=55
        val lit=checkNotNull(read(6,18))
        check(lit.bearings.size==1 && lit.receipt?.contains("+55 copper")==true)
        val road=WaterRoad(IntArray(28).apply { this[27]=0x54524c31 },6)
        val chart=NightChart()
        fun see(sid:Long,time:Long,p:WayfirePage)=chart.observe(sid,time,0.5,0.0,1L,
            -3,-3,7,7,IntArray(49),null,null,null,null,emptyList(),null,road,
            com.shamelessabyss.vesperwake.core.Biome.LANTERNFEN,6f,6f,p)
        see(6,10,first)
        check(chart.guideToSite(first.bearings[0]))
        see(6,11,active)
        check(chart.guidance?.x==-31)
        see(6,12,lit)
        check(chart.guidance==null && !chart.guideToSite(first.bearings[0]))
        check(chart.guideToSite(lit.bearings.single()))
        see(7,13,lit)
        check(chart.fires==null && chart.guidance==null)
        check(read(7,19)!==lit)
        for((i,v) in listOf(0 to 0,3 to 4,4 to 78900,6 to 3,7 to 5,9 to 2,10 to -30,15 to 1)) {
            check(WayfirePage.decode(sample.copyOf().apply {this[i]=v})==null)
        }
        check(WayfirePage.decode(sample.copyOf(27))==null)
    }

    private fun verifyEmbers() {
        val wild=IntArray(28).apply {
            this[0]=0x574c4431; this[2]=-40; this[3]=76; this[4]=180
            this[10]=4112; this[12]=47; this[14]=3; this[15]=35; this[16]=4
        }
        val page=IntArray(28).apply {
            this[0]=0x454d4231; this[2]=4112; this[6]=-40; this[7]=76; this[9]=1
        }
        val batch=LumenQuadBatch(EmberWindow.QUADS+18,18)
        val tight=LumenQuadBatch(EmberWindow.QUADS+17,18)
        val names=mutableSetOf<String>()
        var cases=0
        for(id in 1..10)for(skill in 7..11)for(stage in 1..3)for(reach in 0..1)
            for(legal in 0..1)for(ideal in 0..1) {
            val open=stage==2 && legal==1
            wild[5]=if(open)3 else 2
            wild[8]=if(open && reach==1)88 else 0
            wild[11]=id
            page[1]=id; page[3]=stage; page[5]=if(stage==3)12 else 20
            page[4]=if(ideal==1)10 else 2
            page[8]=skill; page[10]=if(stage==3)7 else 0; page[11]=reach
            page[12]=if(stage==2)ideal else 0
            val window=checkNotNull(EmberWindow.read(page,wild))
            val canHit=open && reach==1
            check(window.action==canHit && window.progress in 0f..1f)
            check((window.cue==EmberWindow.Cue.PRECISE)==(canHit && ideal==1))
            check((window.cue==EmberWindow.Cue.MOVE)==(open && reach==0))
            check((window.instruction()=="7 bonus damage")==(stage==3))
            val road=WaterRoad(IntArray(28),1L,wild,ember=window)
            check(window.name in road.prompt() && "+50%" !in road.prompt())
            check(road.status()?.isNotBlank()==true && (road.slot(3)==88)==canHit)
            names+=window.name
            // The decoded observation must survive reuse of its scratch buffer.
            val copy=page.copyOf()
            page.fill(0)
            check(EmberWindow.read(page,wild)==null)
            window.draw(batch,80f,60f,-3.5,4.25,32f,true)
            check(batch.count==EmberWindow.QUADS && batch.attempted==batch.count && batch.dropped==0)
            // Actual moving socket at (112,76). No quad covers the centre
            // or enters the horizontal armour chips at y +/- eight pixels.
            for(i in 0 until batch.count) {
                val offset=i*16
                val f=batch.floats
                check(f[offset]<f[offset+2] && f[offset+1]<f[offset+3])
                check(f[offset+3]<=60f || f[offset+1]>=92f)
                check(f[offset]>=80f && f[offset+2]<=144f)
                check(batch.flags[i]==0)
            }
            batch.clear()
            window.draw(tight,80f,60f,-3.5,4.25,32f,true)
            check(tight.attempted==0 && tight.dropped==0)
            copy.copyInto(page)
            cases++
        }
        check(names.size==10)
        page[3]=2; page[5]=20; page[4]=9; page[10]=0; page[12]=1
        wild[5]=1; wild[8]=88
        fun draw(animate:Boolean):Int {
            batch.clear()
            checkNotNull(EmberWindow.read(page,wild)).draw(batch,80f,60f,-3.5,4.25,32f,animate)
            return batch.floats.contentHashCode()
        }
        val first=draw(true)
        val still=draw(false)
        page[4]=10
        check(first!=draw(true) && still==draw(false))
        wild[8]=0
        check(EmberWindow.read(page,wild)?.action==false)
        wild[8]=88
        check(EmberWindow.read(IntArray(27),wild)==null && EmberWindow.read(page,IntArray(27))==null)
        for((i,v) in listOf(0 to 0,1 to 0,1 to 7,2 to 4113,3 to 0,3 to 4,4 to 0,4 to 21,
                5 to 37,6 to -39,7 to 77,8 to 6,8 to 12,10 to 1,11 to -1,12 to 2)) {
            check(EmberWindow.read(page.copyOf().apply { this[i]=v },wild)==null)
        }
        for((i,v) in listOf(0 to 0,10 to 4111,12 to 0,12 to 181,14 to 1,14 to 4,15 to 0,16 to 0)){
            check(EmberWindow.read(page,wild.copyOf().apply { this[i]=v })==null)
        }
        println("EMBER_HUD_PASS "+cases+" cues, ten motions, stale data, critical timing, reduced motion and 24-quad reserve")
    }

    fun verify() {
        AfflictionChecks.verify()
        verifyEmbers()
        WayfireChecks.verify()
        verifyWayfires()
        verifyCounterlight()
        verifyPatrolLock()
        verifyReadout()
        verifyPlate()
        verifyInputs()
        val routes=HuntNotes.routes
        val arts=HuntNotes.returns
        check(routes.map { it.id }==(1..10).toList())
        check(routes.map { it.relic }.distinct().size==10 && routes.map { it.offering }.distinct().size==10)
        check(arts.flatMap { it.effects }.sorted()==(1..11).toList())
        check(arts.map { it.focus }==listOf(60,0,60,40,90))
        check(arts.map { checkNotNull(nightButtonPixels(it.name)).contentHashCode() }.distinct().size==5)
        val wild=IntArray(28).apply { this[0]=0x574c4431;this[22]=1;this[24]=1 }
        val roots=IntArray(28).apply { this[7]=100 }
        val trail=IntArray(28).apply { this[27]=0x54524c31 }
        val river=IntArray(28).apply { this[9]=3 }
        val stock=BackpackCatalog.fromStock(1,0,2,0,false)
        fun field(w:IntArray=wild,places:SiteSurvey?=null,classic:Boolean=false)=HuntGuide(
            WaterRoad(trail,6,w,RootsPanel(0,roots,IntArray(0),IntArray(0),if(classic) IntArray(0) else river),places),stock)
        for((index,art) in arts.withIndex()) {
            val panel=RootsPanel(0,roots,IntArray(0),IntArray(0),focusWord=(7+index) shl 8)
            check(art.name==panel.skillName)
        }
        val expected=listOf("S","S","SM","SL","SEE","SEL","SS","SME","SSL","SLL")
        val original=wild.copyOf()
        for((i,route) in routes.withIndex()) {
            check(route.cost.joinToString(""){ it.name.take(1) }==expected[i])
            check(field(classic=true).costs(route)==listOf(Tile.STONE))
            check(route.attacks.size==3)
            for((j,effect) in route.attacks.withIndex()) {
                val duel=wild.copyOf().apply { this[11]=route.id;this[14]=1;this[13]=3;this[19]=effect }
                val label=WaterRoad(trail,6,duel).attack()
                check(label==if(j==2) route.finale else HuntNotes.effect(effect))
                check(HuntNotes.answer(effect)==if(effect%2==1) "Deflect" else "Ground")
                check(HuntNotes.art(effect).name.isNotBlank())
                check(!field(duel).claimed(route.id))
            }
        }
        check(wild.contentEquals(original))
        val start=field(wild.copyOf().apply { this[22]=0;this[24]=0 })
        check("Chime" in start.heading())
        check("short 2" in start.supplies(routes.first()).single())
        check(start.recipes(routes.last()).map { it.plan }==
            listOf(BackpackCatalog.Plan.PRESS_STONE,BackpackCatalog.Plan.KINDLE_LUMEN))
        check(field().recipes(routes.first()).isEmpty())
        check(field().recipes(routes.last()).single().plan==BackpackCatalog.Plan.KINDLE_LUMEN)
        check(field().status(8)=="Other blight" && field().status(10)=="Needs six seals")
        val point=NightHeading("Auroral Net",'5',-21,9,0)
        check(field(places=SiteSurvey(0,null,listOf(point))).landmark(routes[2])==null)
        check(field(places=SiteSurvey(16,null,listOf(point))).landmark(routes[2])==point)
        check(HuntGuide(null,stock).station==0)
        val station=wild.copyOf().apply { this[11]=1 }
        check(field(station).status(1)=="Site found")
        station[26]=85
        check(field(station).status(1)=="Call here")
        station[12]=1;station[23]=1
        check(field(station).status(1)=="Rematch here")
        station[26]=90
        check(field(station).station==0 && !field(station).claimed(1))
        val sixth=wild.copyOf().apply { this[12]=0x6f;this[23]=6 }
        check("Ascension" in field(sixth).heading() && field(sixth).status(10)=="Defeat Furnace")
        for(blight in 1..2) {
            val done=wild.copyOf().apply {
                this[12]=if(blight==1) 0x37f else 0x3bf
                this[24]=blight
                this[22]=17
                this[23]=7
            }
            check("All nine" in field(done).heading())
            check((1..10).count { field(done).claimed(it) }==9)
            check(field(done).status(if(blight==1)8 else 7)=="Other blight")
            done[26]=90
            check("All nine" !in field(done).heading())
        }
        println("HUNTS_PASS ten routes, five returns, 30 warning names, history gates, recipe links and site privacy")
    }
}
