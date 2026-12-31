// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Exercise the actual field quads at the existing touch centers. */
internal object FieldStripChecks {
    @JvmStatic fun main(args:Array<String>) = verify()

    // Exercise the production header and all three touch regions together.
    private fun verifyTrail(b:LumenQuadBatch,font:LumenUiAtlas) {
        var peak=0
        for(cave in listOf(false,true)) for(d in listOf(1f,1.35f,2f,3f))
        for(span in listOf(240,288,342)) {
            val w=span*d
            val h=48*d
            val a=IntArray(28).apply {
                this[27]=0x54524c31; this[10]=if(cave)23 else 3
                if(cave){this[0]=66; this[2]=2}
            }
            val p=IntArray(28).apply {
                this[0]=0x574c4431; this[8]=80; this[9]=if(cave)99 else 83; this[24]=2
                if(cave)this[21]=15 else {
                    this[1]=29; this[19]=0x42570663; this[26]=98
                }
            }
            val words=p.copyOf()
            val page=RootsPanel(0,IntArray(28).apply{this[7]=90; this[0]=RootsPanel.QUERY},IntArray(0),IntArray(0))
            val road=WaterRoad(a,99,p,page)
            check(road.prompt()==if(cave)"Take Mossbound pick" else "Wax garden")
            val labels=if(cave)listOf("Cut down","Awaken Chime","") else listOf("Cut down","Chime lift","Wax -1 moss")
            val detail=if(cave)"Depth 15 / Deep Crystal Shale" else "Briar bear / Cloudpine"
            val expected=listOf(road.prompt()+detail)+labels
            b.clear()
            road.hud(b,font,0f,0f,w,h)
            road.wildBar(b,font,0f,h,w,h)
            check(b.dropped==0 && b.count<=128 && p.contentEquals(words))
            peak=maxOf(peak,b.count)
            val letters=IntArray(4)
            val icons=IntArray(4)
            val f=b.floats
            for(i in 0 until b.count) {
                val k=i*16
                val lane=if(f[k+1]<h)0 else 1+((f[k]+f[k+2])*1.5f/w).toInt()
                val l=if(lane==0)0f else (lane-1)*w/3
                val r=if(lane==0)w else lane*w/3
                check(f[k]>=l-.01f && f[k+2]<=r+.01f && f[k+1]>=0 && f[k+3]<=if(lane==0)h+.01f else 2*h+.01f)
                check(b.flags[i] and LumenQuadBatch.FLAG_CRITICAL!=0)
                if(b.flags[i] and 255==LumenQuadBatch.TEX_UI) {
                    if(f[k+5]>=114f/256)icons[lane]++ else letters[lane]++
                }
            }
            for(i in 0..3) {
                check(letters[i]==expected[i].count{it!=' '}) { "${expected[i]} $span ${letters[i]} ${icons[i]}" }
                if(i>0) {
                    val side=road.side((i-.5f)/3,true)
                    check(side==i+2 && road.command(side)==labels[i-1] && road.permits(side)==labels[i-1].isNotEmpty())
                    if(labels[i-1].isEmpty())check(icons[i]==0)
                }
                if(span==342 && expected[i].isNotEmpty())check(icons[i]==1)
            }
        }
        println("TRAIL 24 garden and cave layouts, peak $peak quads")
    }

    private fun supper(b:LumenQuadBatch,font:LumenUiAtlas) {
        for(verb in listOf(220,221))for(slot in 3..6) {
            val camp=IntArray(28).apply {
                this[0]=RootsPanel.QUERY; this[slot]=verb; this[7]=60; this[8]=11
                this[10]=if(verb==220)1 else 0
                this[13]=1; this[15]=42; this[16]=17; this[22]= -1; this[23]= -1
            }
            val panel=RootsPanel(6,camp,IntArray(0),IntArray(0))
            val price=checkNotNull(RootsPanel.thirdBowl(camp))
            check(panel.title=="Third bowl   /   Life 60" && panel.detail==price)
            check("1 wood" in price && ("1 moss" in price)==(verb==220))
            check(NightStores.from(null,camp,null,null).cabin.last()=="Third bowl  ·  $price")
            // The quarry may quote cabin materials even when the Hero has no earth.
            val quoted=camp.copyOf().apply { this[22]=6; this[23]=3 }
            check(NightStores.from(null,quoted,null,null).cabin.last()=="Third bowl  ·  $price")
            quoted[slot]=0
            check(NightStores.from(null,quoted,null,null).cabin.last()=="Cabin here  ·  6 timber + 3 earth")
            for(home in 2..3) {
                val away=camp.copyOf().apply { this[17]=home; this[18]= -120; this[19]=4 }
                val visit=RootsPanel(6,away,IntArray(0),IntArray(0))
                val bearing=if(home==2)"Home W 162 Up 13" else "Repair W 162 Up 13"
                val status=if(home==2)bearing else "$bearing   /   Spawn active"
                val road=WaterRoad(IntArray(28).apply { this[27]=0x54524c31 },99,
                    IntArray(28).apply { this[0]=0x574c4431 },visit)
                check(visit.title==panel.title && visit.detail==price && visit.status==status)
                check(visit.enabled(slot+3) && visit.verb(slot+3)==verb)
                check(NightStores.from(null,away,null,null).cabin.last()=="Third bowl  ·  $price")
                // Ordinary play paints only the ribbon and caption. The full
                // header below must not be needed to know the price before tapping.
                val quiet=road.quietField(false)
                check(road.extra && quiet && !visit.dead)
                val ribbon=checkNotNull(FieldRibbon.forPage(road.roots))
                val action=if(verb==220)"Stew +40" else "Rest +15"
                check(ribbon.items.map { it.label }==listOf("Trail",action))
                check(ribbon.side(.75f)==slot+3 && road.permits(slot+3))
                val caption=checkNotNull(road.fieldStatus(quiet))
                val cost=if(verb==220)"1 wood + 1 moss" else "1 wood"
                check(caption==cost+" · "+bearing+if(home==3)" · Spawn active" else "")
                check(caption!=visit.detail && caption.length<=62)
                for(width in listOf(240,360,568)) {
                    b.clear()
                    val row=minOf(width-8f,ribbon.items.size*48f*2.05f)
                    ribbon.draw(b,font,4f,0f,row,48f)
                    val buttons=b.count
                    val room=if(width==568)0f else 40f
                    check(FieldCaption.status(b,font,caption,width,1f,width*.5f,52f,room,false,null)==
                        caption.count { it!=' ' })
                    var letters=0
                    for(i in 0 until b.count) {
                        if(b.flags[i] and 255!=LumenQuadBatch.TEX_UI)continue
                        val k=i*16
                        val f=b.floats
                        check(f[k]>=0f && f[k+2]<=width && f[k+3]-f[k+1]>=9f)
                        if(i<buttons) {
                            check(f[k+1]>=0f && f[k+3]<=48f)
                            letters++
                        } else check(f[k+1]>=52f && f[k+3]<=82f)
                    }
                    check(b.dropped==0 && b.criticalDrops==0 && letters==("Trail"+action).count { it!=' ' })
                }
                // Count price and bearing ink separately on a narrow display.
                b.clear()
                visit.bar(b,font,0f,0f,240f,48f)
                val strip=b.count
                check(FieldCaption.status(b,font,status,240,1f,120f,162f,40f,false,null)==status.count { it!=' ' })
                var ink=0
                for(i in 0 until b.count) {
                    val k=i*16
                    val f=b.floats
                    if(b.flags[i] and 255!=LumenQuadBatch.TEX_UI || f[k+5]>=114f/256)continue
                    if(i<strip && f[k+1] !in 24f..47f)continue
                    check(f[k]>=0f && f[k+2]<=240f && f[k+3]-f[k+1]>=9f)
                    if(i<strip)ink++
                }
                check(b.dropped==0 && ink==price.count { it!=' ' })
                val spent=RootsPanel(6,away.copyOf().apply { this[slot]=0 },IntArray(0),IntArray(0))
                check(spent.detail=="$bearing   /   11W 0S "+away[10]+"M")
                check(spent.fieldCaption==spent.status && cost !in spent.fieldCaption)
                if(home==3)check(spent.status=="Damaged home   /   Spawn will receive you")
            }
            for((i,value) in listOf(0 to 0,7 to 100,7 to 0,8 to 0,13 to 0,14 to 1,21 to 1,27 to 1,
                slot to 0,10 to (1-camp[10]))) {
                val changed=camp.copyOf().also { it[i]=value }
                check(RootsPanel.thirdBowl(changed)==null)
            }
        }
    }

    private fun feedGills(b:LumenQuadBatch,font:LumenUiAtlas) {
        // All four Grove keys can be occupied. Read the real row, including
        // the route back to Trail. Never put this spend on the smart tool.
        for(slot in 3..6) {
            val p=IntArray(28).apply {
                this[0]=RootsPanel.QUERY
                this[7]=96; this[9]=1; this[15]=-22; this[16]=44
                this[17]=1; this[18]=15; this[24]=23
                for(i in 3 until slot)this[i]=intArrayOf(126,128,129)[i-3]
                this[slot]=136
            }
            fun panel(index:Int)=RootsPanel(index,p,IntArray(0),IntArray(0))
            val v=panel(1)
            val road=WaterRoad(IntArray(28).apply { this[27]=0x54524c31 },99,
                IntArray(28).apply { this[0]=0x574c4431 },v)
            val keys=checkNotNull(FieldRibbon.forPage(v))
            val key=keys.items.last()
            check(key.id==40136 && key.side==slot+3 && key.label=="Feed 1 moss")
            check(keys.side(1f-.5f/keys.items.size)==key.side && road.permits(key.side))
            check(FieldStrip.actionMark(v,136)==13 && NightSound.accepted(136,0)==18)
            check(FieldRibbon.forPage(panel(0))==null && Sporelight.tended(panel(0),3,2)==null)
            val caption=checkNotNull(road.fieldStatus(road.quietField(false)))
            check("grow sooner" in caption)
            val paid=checkNotNull(Sporelight.tended(v,3,2))
            check("-1 moss" in paid && Sporelight.tended(v,3,3)==null && Sporelight.tended(v,3,1)==null)
            for(width in listOf(240,320,568)) {
                b.clear()
                keys.draw(b,font,4f,0f,minOf(width-8f,keys.items.size*48f*2.05f),48f)
                var letters=0
                for(i in 0 until b.count)if(b.flags[i] and 255==LumenQuadBatch.TEX_UI) {
                    val q=i*16
                    check(b.floats[q]>=0f && b.floats[q+2]<=width && b.floats[q+3]-b.floats[q+1]>=9f &&
                        b.floats[q+1]>=0f && b.floats[q+3]<=48f) { "Grove key $slot width $width glyph $letters" }
                    letters++
                }
                check(letters==keys.items.sumOf { item->item.label.count { it!=' ' } })
                for(line in listOf(caption,paid))
                    check(FieldCaption.status(b,font,line,width,1f,width*.5f,52f,40f,false,null)==line.count { it!=' ' })
                check(b.dropped==0 && b.criticalDrops==0)
            }
            p[slot]=0
            check(!panel(1).enabled(key.side) && Sporelight.tended(panel(1),3,2)==null)
        }
    }

    fun verify() {
        PauseBorderChecks.verify()
        PauseSealChecks.verify()
        val font=LumenUiAtlas.bake()
        val batch=LumenQuadBatch(320,320)
        supper(batch,font)
        verifyTrail(batch,font)
        feedGills(batch,font)
        // Count the quads above the three action keys, independent of the
        // label ink. Moved controls can leave room for only one readout.
        fun meters(phase:Int,health:Boolean,cue:Boolean):Int {
            val wild=IntArray(28).apply {
                this[0]=0x574c4431; this[4]=180; this[6]=60
                this[8]=if(phase==3)88 else 86; this[9]=87; this[11]=1
                this[12]=135; this[13]=1; this[14]=phase; this[15]=30; this[26]=90
            }
            val encounter=WaterRoad(IntArray(28),999,wild,null)
            batch.clear()
            encounter.wildBar(batch,font,4f,60f,342f,48f,health,cue)
            check(batch.count>12 && batch.dropped==0)
            return (0 until batch.count).count { batch.floats[it*16+1]<60f }
        }
        check(meters(1,false,false)==5)
        check(meters(1,true,false)==1)
        check(meters(1,false,true)==4)
        check(meters(1,true,true)==0)
        check(meters(2,true,true)==1)
        check(meters(3,true,true)==1)
        for(ch in Char.MIN_VALUE..Char.MAX_VALUE) check(font.glyph(ch)===font.glyph(ch))
        val ink=LumenQuadBatch(2)
        ink.text(font, "A   B", 0f, 0f, 14f, -1)
        check(ink.count==2 && ink.dropped==0 && ink.floats[16]==font.measureWidth("A   ",14f))
        val labels=listOf("Call Walking Furnace","Call Oracle of Ash","Core drill","Cut E 1","Deflect","Echo -1 stone")
        for (w in 70..210 step 5) for (label in labels) {
            batch.clear()
            batch.actionLabel(font,label,w*.5f,24f,w.toFloat(),48f,-1,LumenQuadBatch.FLAG_CRITICAL)
            check(batch.dropped==0 && batch.count==label.count { it!=' ' })
            var lines=0
            var y=-1f
            repeat(batch.count) {
                val i=it*16
                val f=batch.floats
                check(f[i]>=-.01f && f[i+2]<=w+.01f && f[i+1]>=0 && f[i+3]<=48.01f)
                if(y!=f[i+1]) { y=f[i+1]; lines++ }
            }
            check(lines in 1..2)
            if(label=="Call Walking Furnace" && w<120) check(lines==2)
        }
        batch.clear()
        val sample=listOf(
            0 to intArrayOf(),
            1 to intArrayOf(120,121,122),
            1 to intArrayOf(0,0,0,123),
            2 to intArrayOf(144,145,147,154),
            2 to intArrayOf(144,153,150,155),
            2 to intArrayOf(144,153,156),
            3 to intArrayOf(163,164,165,176),
            3 to intArrayOf(),
            3 to intArrayOf(169),
            3 to intArrayOf(170,171,173),
            3 to intArrayOf(163,164,166,172),
            3 to intArrayOf(160),
            3 to intArrayOf(161),
            3 to intArrayOf(163),
            4 to intArrayOf(190,195,201,202),
            5 to intArrayOf(210,211,212,213),
            6 to intArrayOf(215,216,217,220),
            8 to intArrayOf(132,133,134,135)
        )
        var peak=0
        for((page,actions) in sample) for(n in listOf(4,6)) {
            val p=IntArray(28).apply {
                this[0]=RootsPanel.QUERY
                this[7]=if(160 in actions) 0 else 95
                this[8]=999
                this[11]=123456
                this[15]=2
                this[17]=if (155 in actions || 156 in actions) 0 else 3
                if(155 in actions)this[9]=-3
                if(156 in actions)this[9]=2
                this[18]=2
                this[27]=when {
                    page==5 -> 25
                    161 in actions -> 2
                    176 in actions -> 129 or (1 shl 22)
                    163 in actions -> 129
                    170 in actions -> 1024+512+256
                    page==3 -> 256
                    else -> 0
                }
                actions.copyInto(this,3)
            }
            val before=p.copyOf()
            val panel=RootsPanel(page,p,IntArray(0),IntArray(0),
                IntArray(10).apply { this[9]=if(n==6)1 else 0 })
            for(i in 0 until n) {
                val hit=panel.extraSide((i+.5f)/n,2)
                check(hit==when {
                    page==2 && i==2 -> 16
                    163 in actions && i==3 -> 18
                    else -> i+10
                })
                check(panel.label(i+10).isNotEmpty())
            }
            if(page!=0)for(i in 0..3) {
                val hit=panel.extraSide((i+.5f)/4f,1)
                check(hit==6+i && panel.enabled(hit)==(p[3+i]!=0))
                check(panel.label(hit).isNotEmpty()==panel.enabled(hit))
            }
            for(width in listOf(288f,342f,388f,432f)) {
                val h=when(width) { 388f->64.5f;432f->72f;else->48f }
                batch.clear()
                panel.bar(batch,font,3f,20f,width,h)
                peak=maxOf(batch.count,peak)
                check(batch.dropped==0 && batch.count<=196)
                val labels=IntArray(4)
                var banners=0
                for(i in 0 until batch.count) {
                    val k=i*16
                    val f=batch.floats
                    check(f[k]>=2.999f && f[k]<f[k+2] && f[k+2]<=3.001f+width)
                    check(f[k+1]>=19.999f && f[k+1]<f[k+3] && f[k+3]<=20.001f+3*h)
                    check(batch.flags[i] and LumenQuadBatch.FLAG_CRITICAL != 0)
                    if(batch.flags[i] and 255 != LumenQuadBatch.TEX_UI) continue
                    check(f[k+4] in 0f..1f && f[k+5] in 0f..1f && f[k+6] in 0f..1f && f[k+7] in 0f..1f)
                    if(f[k+5]>=177/256f) { banners++; continue }
                    if(f[k+1] in 20f+h..<20f+2*h) {
                        val slot=((f[k]-3f)*4/width).toInt()
                        check(slot in 0..3 && f[k+2]<=3.001f+width*(slot+1)/4)
                        labels[slot]++
                    }
                }
                if(page!=0) for(slot in 0..3) check((labels[slot]>0)==panel.enabled(slot+6))
                check(banners==if(page!=0 && (3..6).any { p[it]==0 })1 else 0)
            }
            check(p.contentEquals(before))
        }
        for(verb in listOf(170,174,175)) {
            val p=IntArray(28).apply {
                this[0]=RootsPanel.QUERY
                this[7]=90
                this[3]=verb
                this[27]=256+512+1024
            }
            val shore=RootsPanel(3,p,IntArray(0),IntArray(0))
            check(FieldStrip.actionMark(shore,verb)==22 && NightSound.accepted(verb,0)==25)
            val offer=shore.label(6)
            val market=NightStores.from(p,null,null,null).market
            // An earlier RootsPanel may not know the coastal variants. Only
            // display an offered service when it has a real resource label.
            check(market.last()==(offer.ifBlank { "A bite on your line" }))
            check(" = " !in offer)
        }
        for(n in 0..6) {
            val p=IntArray(28).apply {
                this[0]=RootsPanel.QUERY
                this[7]=20
                this[8]=3
                this[11]=125
                this[27]=129 or (n shl 22)
                intArrayOf(163,164,165,172).copyInto(this,3)
            }
            val stall=RootsPanel(3,p,IntArray(0),IntArray(0))
            check(stall.label(6)==if(n>=4)"Sell1 +120C = 245" else "Sell1 +100C = 225")
            check(stall.label(7)==if(n>=1)"Lamp -25C = 100" else "Lamp -40C = 85")
            check(stall.label(8)==if(n>=4)"Soil2 -8C = 117" else "Soil2 -10C = 115")
            check(stall.label(9)==if(n>=2)"Heal +70 -20C = 105" else "Heal +40 -20C = 105")
            val roster=NightStores.from(p,null,null,null).market
            check(roster.last()==(6..9).joinToString("\n") { stall.label(it) })
            check(roster.any { it.startsWith("Bran") }==(n>=4))
            for(reserve in 0..1){
                val scene=LumenQuadBatch(88,reserve)
                stall.drawCast(scene,100f,80f,0.0,0.0,20f,.5,-.72,0L)
                check((scene.count>0)==(n>0 && reserve==0) && scene.dropped==0)
            }
        }
        for(n in listOf(-4,-3,-2,2,3,4)) {
            val v=if(n<0)155 else 156
            val p=IntArray(28).apply {
                this[7]=100
                this[9]=n
                this[3]=v
            }
            val panel=RootsPanel(2,p,IntArray(0),IntArray(0))
            check("1 moss" in panel.detail && "Lumen" in panel.detail)
            check(NightSound.accepted(v,0)==EidolithNativeRuntime.SOUND_CRAFT)
            for(reserve in 0..1) {
                val scene=LumenQuadBatch(26,reserve)
                panel.drawCast(scene,100f,80f,-2.5,0.0,20f,-2.5,-.72,30L)
                check((scene.count>0)==(reserve==0) && scene.dropped==0)
                val edge=if(n<0)70f else 110f
                for(i in 0 until scene.count) {
                    val q=i*16
                    val f=scene.floats
                    check(f[q]>=edge && f[q+2]<=edge+20f && f[q+1]>=60f && f[q+3]<=80f)
                }
            }
        }
        check(NightSound.accepted(97,0)==NightSound.accepted(98,0) && NightSound.accepted(97,0)!=null)
        println("FIELD_STRIP_PASS ${sample.size*8} batches, peak $peak/320, exact touch centers and no inactive action labels")
    }
}
