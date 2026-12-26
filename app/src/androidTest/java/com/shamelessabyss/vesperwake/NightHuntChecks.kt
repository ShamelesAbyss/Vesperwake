// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.BackpackCatalog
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

    fun verify() {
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
