// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.Tile

internal object FieldRibbonChecks {
    private fun watchedLine() {
        val live=IntArray(28).apply { this[27]=0x54524c31 }
        val wild=IntArray(28).apply { this[0]=0x574c4431; this[1]=26; this[8]=80 }
        val p=IntArray(28).apply { this[0]=RootsPanel.QUERY; this[7]=100 }
        val batch=LumenQuadBatch(32)
        val font=LumenUiAtlas.bake()
        for(side in listOf(-1,1))for(stage in 1..2) {
            val house=Homestead(42,6,1,1,IntArray(13),IntArray(13),side*6,stage)
            fun view(words:IntArray=wild,page:Int=0,post:Homestead?=house)=WaterRoad(live,54,words,
                RootsPanel(page,p,IntArray(0),IntArray(0)),house=post)
            val road=view()
            fun key(visit:WaterRoad=road,x:Double=42.5,y:Double=5.279,ground:Boolean=true,session:Long=54L)=
                FieldRibbon.forBank(visit,x,y,ground,true,session)
            check(key(session=0L)==null && key(session=53L)==null && key(view(page=3))==null)
            check(key(view(post=null))==null && key(x=42.5-2*side)==null && key(x=42.5+7*side)==null)
            check(key(y=6.28)==null && key(ground=false)==null)
            for((index,value) in listOf(5 to 8,5 to 9,8 to 96,9 to 99,11 to 7,14 to 1,
                19 to 0x42570663,20 to -1,22 to 2,26 to 85,26 to 94)) {
                check(key(view(wild.copyOf().also { it[index]=value }))==null)
            }
            for(step in -1..6) {
                val x=42.5+step*side
                val ribbon=checkNotNull(key(x=x))
                val mark=if(stage==1)"Sedge" else "Bite"
                val dir=if(side<0)"W" else "E"
                val label=if(step==6)"Open Trail" else "Trail · $mark $dir "+(6-step)
                check(ribbon.items.single().label==label && ribbon.side(0f)==17 && ribbon.side(1f)==17)
                check(ribbon===FieldRibbon.forBank(road,x,5.279,true,false,0L))
                for(width in listOf(144f,192f)) {
                    batch.clear()
                    ribbon.draw(batch,font,0f,0f,width,48f)
                    val f=batch.floats
                    check(batch.dropped==0 && batch.criticalDrops==0)
                    check((0 until batch.count).count {
                        val k=it*16
                        check(f[k]>=0 && f[k+2]<=width && f[k+1]>=0 && f[k+3]<=48f)
                        batch.flags[it] and 255==LumenQuadBatch.TEX_UI
                    }==label.count { it!=' ' })
                }
            }
        }
    }

    fun verify(){
        watchedLine()
        val a=IntArray(28).apply{this[27]=0x54524c31}
        val p=IntArray(28).apply{this[0]=RootsPanel.QUERY;this[7]=80;this[3]=124;this[4]=125}
        fun page(id:Int)=RootsPanel(id,p,IntArray(0),IntArray(0))
        val road=WaterRoad(a,999,IntArray(28),page(0))
        check(road.quietField(false) && !road.quietField(true))
        check(FieldRibbon.forPage(page(0))==null)
        check(FieldChoice.best(road,Tile.AIR,false,false,0)==FieldChoice.GROVE)
        check(FieldChoice.best(road,Tile.EARTH,false,true,13,validBuild=true)==FieldChoice.BUILD)
        check(FieldChoice.best(road,Tile.AIR,false,false,13)==FieldChoice.TRADE)
        check(FieldChoice.best(road,Tile.AIR,true,false,13)==0)
        val keys=FieldRibbon.forPage(page(1))!!
        check(keys.items.map{it.label}==listOf("Trail","Chop","Take logs"))
        check(keys.side(0f)==10 && keys.side(.5f)==6 && keys.side(1f)==7)
        p[3]=163;p[4]=165;p[5]=169;p[6]=172
        check(FieldChoice.nearby(p)==FieldChoice.FISH)
        check(FieldRibbon.forPage(page(3))!!.items.map{it.side}==listOf(10,8))
        p.fill(0,3,7)
        val offer=IntArray(28).apply {
            this[0]=0x574c4431;this[8]=80;this[9]=99;this[11]=7;this[24]=3;this[26]=85
        }
        val free=WaterRoad(a,999,offer,page(0))
        check(!free.quietField(false) && free.permits(5) && free.permits(4))
        for(phase in 1..5) {
            val live=offer.copyOf().apply {
                this[14]=phase;this[26]=90;this[9]=if(phase==1)87 else 0
                this[8]=when(phase){1->86;3->88;4->89;5->91;else->0}
            }
            val fight=WaterRoad(a,999,live,page(0))
            check(fight.roots==null && fight.scenery?.page==0)
            check(!fight.quietField(false) && !fight.quietField(true))
            check(fight.permits(5) && fight.command(5)=="Withdraw")
            check(fight.permits(4)==(phase==1))
            check(fight.permits(3)==(phase!=2))
        }
        val river=IntArray(28).apply { this[9]=1 }
        val c4=WaterRoad(a,999,offer,RootsPanel(0,p,IntArray(0),IntArray(0),river))
        check(ActionRose.glyph(23,c4)==ActionRoseArt.CUT && ActionRose.glyph(24,c4)==ActionRoseArt.CHIME)
        check(ActionRose.glyph(25,c4)==ActionRoseArt.HUNT)
        check(ActionRose.localTerms(c4)=="Hunt · 2 stone on claim     Chime · 3 stone")
        check(!ActionRose.wheelEligible(24,c4) && ActionRose.wheelEligible(25,c4))
        check(ActionRose.localTerms(WaterRoad(a,999,offer,page(1)))==null)
        val legacy=WaterRoad(a,999,offer.copyOf().apply {
            this[9]=81;this[24]=0;this[26]=82
        },page(0))
        check(ActionRose.localTerms(legacy)?.contains("permanent")==true)
        check(!ActionRose.wheelEligible(24,legacy) && !ActionRose.wheelEligible(25,legacy))
        for((index,verb) in listOf(8 to 96,26 to 93)) {
            val cost=WaterRoad(a,999,IntArray(28).apply { this[0]=0x574c4431;this[index]=verb },page(0))
            check(!ActionRose.wheelEligible(if(verb==96)23 else 25,cost))
            check("1 Lumen" in ActionRose.localTerms(cost).orEmpty())
            val chosen=FieldChoice.best(cost,Tile.AIR,false,false,0)
            check(chosen==FieldChoice.ROSE) { "verb=$verb result=$chosen inspect=${FieldChoice.inspection(cost)}" }
        }
        val inspect=FieldChoice.best(free,Tile.AIR,false,false,0)
        check(free.firstHunt && inspect==FieldChoice.HUNT_SITE)
        check(FieldChoice.label(free,inspect)=="Hunt site" && free.command(5)=="Call Hollow Choir")
        check(free.permits(5) && free.permits(4) && free.command(4)=="Awaken Chime")
        check("Pay on claim" in free.status().orEmpty())
        check(FieldChoice.best(free,Tile.AIR,false,false,FieldChoice.FISH)==FieldChoice.FISH)
        check(FieldChoice.best(free,Tile.EARTH,false,true,0,validBuild=true)==FieldChoice.BUILD)
        val quiet=WaterRoad(a,999,offer.copyOf().apply { this[8]=0;this[11]=0;this[26]=94 },page(0))
        check(!quiet.firstHunt && FieldChoice.best(quiet,Tile.AIR,false,false,0)==FieldChoice.ROSE)
        check(ActionRose.localTerms(quiet)=="Lamp · 1 earth + 1 stone     Chime · 3 stone")
        check(quiet.command(5)=="Set lamp" && quiet.permits(5))
        // Even the one-post and resting states can carry Cut down in slot 3.
        // Interact must inspect instead of excavating the floor or spending.
        for ((verb,reserved) in listOf(0 to false, 97 to false, 98 to false, 0 to true)) {
            val plot=offer.copyOf().apply {
                this[11]=0;this[26]=verb
                this[19]=0x42570401 or (if(verb==98)32768 else 0) or (if(reserved)16384 else 0)
            }
            val garden=WaterRoad(a,999,plot,page(0))
            val choice=FieldChoice.best(garden,Tile.AIR,false,false,0)
            check(garden.slot(3)==80 && FieldChoice.label(garden,choice)=="Garden")
            check(garden.slot(5)==verb)
            if(verb!=0)check(ActionRose.glyph(25,garden)==
                if(verb==97)ActionRoseArt.ECHO else ActionRoseArt.WAX)
            check(FieldChoice.best(garden,Tile.EARTH,false,true,0,validBuild=true)==FieldChoice.BUILD)
            check(FieldChoice.best(garden,Tile.AIR,false,false,0,vault=true)==FieldChoice.VAULT)
            check(FieldChoice.best(garden,Tile.AIR,false,false,FieldChoice.TRADE)==FieldChoice.TRADE)
            val open=WaterRoad(a,999,plot.copyOf().apply { this[19]=0x42570405;this[26]=0 },page(0))
            check(FieldChoice.best(open,Tile.AIR,false,false,0)==FieldChoice.GARDEN)
            check(FieldChoice.inspection(open)==FieldChoice.GARDEN && "One lamp" in open.status().orEmpty())
            check(open.passingGarden && open.quietField(false) && open.fieldStatus(true)==null)
            check(!open.quietField(true) && open.fieldStatus(false)==open.status())
            check("One lamp on each side" in ActionRose.localTerms(open).orEmpty())
            // Mica, seed 142 at (575,6). An ordinary stride crosses the
            // dig alignment threshold twice without leaving this flower.
            for(dig in intArrayOf(95,80,95)) {
                val crossing=WaterRoad(a,999,open.wild!!.copyOf().apply {
                    this[19]=0x42571e65;this[8]=dig
                },page(0))
                check(crossing.quietField(false) && crossing.fieldStatus(true)==null)
                check(!crossing.quietField(true) && crossing.slot(3)==dig)
                check(FieldChoice.inspection(crossing)==FieldChoice.GARDEN)
                check(ActionRose.localTerms(crossing)==ActionRose.localTerms(open))
            }
            check(!garden.passingGarden && !garden.quietField(false))
            for((word,value) in listOf(5 to 8,5 to 9,8 to 96,9 to 92,11 to 7,16 to 97,20 to -1,22 to 1,25 to 61,26 to 94,26 to 97,26 to 112)) {
                val interrupted=WaterRoad(a,999,open.wild!!.copyOf().apply { this[word]=value },page(0))
                check(!interrupted.passingGarden && !interrupted.quietField(false))
                check(interrupted.fieldStatus(true)==interrupted.status())
            }
            val bare=WaterRoad(a,999,plot.copyOf().apply { this[19]=0;this[26]=0 },page(0))
            check(FieldChoice.best(bare,Tile.AIR,false,false,0)==3)
        }
        for(step in 8..9) {
            fun predator(species:Int=19,phase:Int=0,command:Int=0)=WaterRoad(a,999,IntArray(28).apply {
                this[0]=0x574c4431;this[1]=species;this[5]=step;this[14]=phase;this[26]=command
            },page(0))
            val beast=predator()
            check(beast.quietField(false) && beast.wildlifeWarning==beast.status())
            check(beast.wildlifeWarning.orEmpty().endsWith(if(step==8)"Move now or set a lamp" else "Dodge"))
            check(predator(3).wildlifeWarning==null && predator(phase=1).wildlifeWarning==null)
            check(predator(command=90).wildlifeWarning==null)
        }
        p[27]=256
        val bank=FieldChoice.nearby(p)
        check(bank==FieldChoice.FISH)
        check(!FieldChoice.fishingHere(page(0)) && !FieldChoice.fishingHere(page(1)))
        val trail=RootsPanel(0,p,IntArray(0),IntArray(0),siteHint=bank)
        check(FieldChoice.fishingHere(trail))
        check(FieldRibbon.forPage(page(3))!!.items.map { it.label }==listOf("Trail"))
        // The true purse and the denomination breakdown are different
        // readings of the same Rust page. A quote never looks like payment.
        p[11]=125;p[17]=1;p[18]=25
        check(page(3).detail.endsWith("1B  25C"))
        check(page(3).status=="125 copper  /  Bring 1 moss for bait")
        check(road.status()!="125 copper  /  Bring 1 moss for bait")
        p[3]=169;p[27]=256 or 2048
        val fishing=WaterRoad(a,999,IntArray(28),page(3))
        check(fishing.status()=="125 copper  /  1 moss per catch, faster in rain")
        p[11]=-1;p[12]=1
        check(page(3).status=="8589934591 copper  /  1 moss per catch, faster in rain")
        p[11]=0;p[12]=0
        check(page(3).status.startsWith("0 copper"))
        p[27]=256 or 512
        check(page(3).status.startsWith("Wait for the bite"))
        p[27]=256 or 1024
        check(page(3).status.startsWith("Reel for lamp oil"))
        p[27]=256
        p[7]=100;p[8]=1 // Cooked sale, with one log.
        p[3]=173
        check(page(3).status.startsWith("Sell cooked fish"))
        check(FieldRibbon.forPage(page(3))!!.items.none { it.label.startsWith("Cook") })
        p[3]=0
        // Use the real Market verbs, never the Grove word on closed Trail.
        val quote=p.copyOf().apply {
            this[7]=100
            this[27]=256 or 512 or 2048 or (3 shl 12) or (1 shl 15)
        }
        fun line(word:Int,open:Boolean=false)=RootsPanel(if(open)3 else 0,if(open)quote else p,
            IntArray(0),IntArray(0),castX=word,tide=quote)
        val wild=IntArray(28)
        fun field(word:Int)=WaterRoad(a,999,wild,line(word)).status()
        check(field(601)?.startsWith("Wait for the bite")==true && line(609).lineHint==null)
        val initial=quote[27]
        quote[27]=initial or (1 shl 19)
        check(field(605)?.contains("+3s to reel")==true && field(605)==line(605,true).status)
        check(line(609).lineHint==null)
        wild[20]=-1
        check(field(605)?.startsWith("Loose footing")==true)
        wild[20]=0
        quote[27]=quote[27] xor 2048
        check(OceanLine.shaded(quote) && field(605)=="Bring 1 moss for bait")
        quote[27]=initial or (1 shl 19) or 1024
        check(field(609)=="Make room for Lumen")
        quote[3]=170
        check(field(609)=="Bite!   /   Fish for 1 Lumen")
        quote[3]=0
        quote[27]=initial
        quote[27]=quote[27] or 1024
        quote[3]=170
        quote[4]=173
        check(line(608).lineHint==null && line(0).lineHint==null)
        for(word in 609..612) {
            check(field(word)=="Bite!   Fish +1 Lumen   /   Market +125C")
            check(line(word,true).status=="Bite!   Reel +1 Lumen   /   Market +125C")
        }
        check(FieldRibbon.forPage(line(609,true))!!.items.map { it.label }==listOf("Trail","Reel +1 Lumen"))
        wild[20]=-1
        check(field(609)?.startsWith("Loose footing")==true)
        wild[20]=0
        quote[4]=171
        check(field(609)?.endsWith("Cook to heal")==true)
        quote[3]=0
        check(field(609)?.contains("Lumen")==false)
        quote[4]=173
        check(field(609)?.endsWith("125C for cooked fish")==true)
        // Trail's Grove count still says one log. The live Market page
        // owns both the price and the choices shown on the fishing line.
        quote[7]=42;quote[8]=0
        check(field(609)?.endsWith("25C for fresh fish")==true)
        check(line(609,true).label(7)=="Fresh +25C = 25")
        check(FieldRibbon.forPage(line(609,true))!!.items.single().label=="Trail")
        quote[3]=170
        for(word in 609..612) {
            check(field(word)=="Bite!   Fish +1 Lumen   /   Market +25C")
            check(line(word,true).status=="Bite!   Reel +1 Lumen   /   Market +25C")
        }
        check(FieldRibbon.forPage(line(609,true))!!.items.map { it.label }==listOf("Trail","Reel +1 Lumen"))
        quote[4]=0
        check(field(609)?.contains("Market")==false)
        quote[27]=256
        check(line(609).lineHint==null)
        p[27]=1
        check(FieldChoice.nearby(p)==FieldChoice.TRADE)
        p[27]=256
        p[7]=0
        check(FieldRibbon.forPage(page(3))==null && FieldChoice.nearby(p)==0 && !FieldChoice.fishingHere(trail))
    }
}
