// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.*

/** JVM-readable display tests. No world, inventory, gameplay or save fixture. */
internal object NightEquipmentChecks {
    @JvmStatic fun main(args:Array<String>) {
        verify()
        verifyCardCache()
        verifyMap()
        verifySound()
        verifyHero()
        println("NIGHT_PACK_INDEX_PASS 9 slots, 28 patterns, cross-hand warnings, ammunition, validation and isolation")
        println("NIGHT_MAP_PASS visibility, signed coordinates, viewport, session, marker, Lumen budget, retention")
        println("NIGHT_SOUND_PASS material, receipt, ammunition, proximity throttling and combat transitions")
        println("NIGHT_HERO_PASS six v1 looks, handedness, quivers, armor, stowed weapons, portrait and Lumen bounds")
    }

    fun verifyHero() {
        val hero=HeroIdentity.newHero().copy(name="Iris")
        val styles=NightLook.styles.map { it.applyTo(hero) }
        check(styles.distinct().size==6 && styles.all {
            it.name==hero.name && it.id==hero.id && HeroIdentity.decode(hero.id.toString(),it.encode())==it
        })
        fun slot(id:Int)=if(id>0) 1 shl (id-1) else 0
        val b=LumenQuadBatch(64)
        val p=IntArray(NightPortrait.WIDTH*NightPortrait.HEIGHT)
        val full=slot(7) or slot(9) or slot(10) or slot(21)
        val ids=listOf(0,1,2,13,14,15,16,23,26,27,28)
        val stowed=mutableSetOf<Int>()
        for(hand in ids) for(ammo in 0..5) for(body in listOf(8,22)) for(charm in listOf(11,24,25)) {
            if(ammo in 1..2) continue
            val shield=if(hand in listOf(0,1,13,27)) slot(6) else 0
            val worn=full or shield or slot(hand) or slot(ammo) or slot(body) or slot(charm)
            check(NightPortrait.hand(worn)==hand)
            check(NightPortrait.emptyBow(worn)==(hand in listOf(2,23,26) && ammo==0))
            if(hand!=0) check(kitItemName(hand) in NightPortrait.description(worn))
            p.fill(0)
            NightPortrait.compose(p,worn)
            check(p.any { it!=0 })
            val panel=RootsPanel(5,IntArray(28),IntArray(0),IntArray(0),worn=worn)
            for(left in listOf(false,true)) for(busy in listOf(false,true)) {
                b.clear()
                val armed=panel.outfit(b,0f,0f,32f,left,0,busy)
                check(armed==(hand!=0 && !busy) && b.dropped==0 && b.count<=64)
                if(busy && left && ammo==0 && body==8 && charm==11)
                    stowed.add(b.floats.copyOf(b.count*16).contentHashCode())
                for(i in 0 until b.count) {
                    val j=i*16
                    val l=b.floats[j]; val t=b.floats[j+1]
                    val r=b.floats[j+2]; val d=b.floats[j+3]
                    check(l<r && t<d && t>=-42f && d<=26f)
                    if(left) check(l>=-38f && r<=26f) else check(l>=-26f && r<=38f)
                }
            }
        }
        check(stowed.size==ids.size)
        verifyArsenal()
    }

    private fun verifyArsenal() {
        val b=LumenQuadBatch(64,64)
        val seen=mutableSetOf<Int>()
        val a=ArsenalFrames.poses
        check(a.size==96*7 && ArsenalFrames.forItem(2)==null)
        for(i in 0 until 96) {
            val j=i*7
            val l=a[j]
            val t=a[j+1]
            val w=a[j+2]
            val h=a[j+3]
            check(w>0 && h>0 && l>=512 && l+w<=1792 && t>=0 && t+h<=512)
            check((l-512)/80==i%16 && (l+w-513)/80==i%16 && t/80==i/16 && (t+h-1)/80==i/16)
            check(a[j+6]>0)
        }
        for(id in listOf(1,6,13,15,28)) {
            val worn=1 shl (id-1)
            val clip=checkNotNull(ArsenalFrames.forItem(id))
            val badge=clip.badge()
            check(badge.size==1024 && badge.count { it!=0 }>18 && seen.add(badge.contentHashCode()))
            val pixels=IntArray(NightPortrait.WIDTH*NightPortrait.HEIGHT)
            ArsenalArt.paintPortrait(pixels,worn)
            check(pixels.count { it!=0 }>30)
            val w=IntArray(28)
            w[0]=0x574c4431
            w[14]=1
            val poses=mutableSetOf<Int>()
            for(tick in 0..23) {
                w[5]=((24-tick) shl 6) or (37 shl 11)
                val s=RootsPanel(0,IntArray(28),IntArray(0),IntArray(0),worn=worn,
                    guarding=if(id==6) 24-tick else 0)
                var rightX=0f
                var rightU=0f
                for(left in listOf(false,true)) {
                    b.clear()
                    check(s.outfit(b,0f,0f,32f,left,0,false,w)==(id!=6))
                    check(b.dropped==0 && b.count in 1..4)
                    val last=b.count-1
                    check(b.flags[last]==(LumenQuadBatch.TEX_SCENE or LumenQuadBatch.FLAG_CRITICAL))
                    val j=last*16
                    val u0=b.floats[j+4]*512
                    val u1=b.floats[j+6]*512
                    val v=b.floats[j+5]*512
                    check(u0 in 512f..1792f && u1 in 512f..1792f && v in 0f..512f && (u1<u0)==left)
                    if(left) check(b.floats[j]==-rightX && u1==rightU)
                    else { rightX=b.floats[j+2]; rightU=u0 }
                    val frame=v.toInt()/80*16+(minOf(u0,u1).toInt()-512)/80
                    check(frame in clip.first until clip.first+clip.count)
                    poses.add(frame)
                    b.clear()
                    s.outfit(b,0f,0f,32f,false,0,false,w,false)
                    val at=(b.count-1)*16
                    check(b.floats[at+4]*512==a[clip.first*7].toFloat())
                    check(b.floats[at+5]*512==a[clip.first*7+1].toFloat())
                }
            }
            check(poses.size>=10 && clip.first+clip.contact in poses)
            if(id==28) {
                w[5]=0
                val staff=RootsPanel(0,IntArray(28),IntArray(0),IntArray(0),worn=worn,castWord=6 or (12 shl 12))
                b.clear()
                staff.outfit(b,0f,0f,32f,false,0,false,w)
                val pos=(b.count-1)*16
                val contact=(clip.first+clip.contact)*7
                check(b.floats[pos+4]*512==a[contact].toFloat() && b.floats[pos+5]*512==a[contact+1].toFloat())
                w[14]=0
                b.clear()
                staff.outfit(b,0f,0f,32f,false,0,false,w)
                check(b.floats[pos+4]*512==a[clip.first*7].toFloat())
            }
            b.artReady=false
            b.clear()
            val panel=RootsPanel(0,IntArray(28),IntArray(0),IntArray(0),worn=worn)
            check(panel.outfit(b,0f,0f,32f,false,0,false,w)==(id!=6))
            check(b.count>0 && (0 until b.count).all { b.flags[it]==LumenQuadBatch.FLAG_CRITICAL })
            b.artReady=true
        }
        println("ARSENAL_PASS 96 UV cells, five clips, badges, mirrored hits, guard, reduced motion and fallback")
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
        check(NightSound.accepted(131,0)==26 && NightSound.accepted(124,0)==26)
        check(NightSound.accepted(173,0)==EidolithNativeRuntime.SOUND_CRAFT)
        check(NightSound.accepted(88,(1 shl 22) or 16)==22)
        check(NightSound.accepted(88,(1 shl 25) or 16)==22)
        check(NightSound.accepted(80,0)==null && NightSound.accepted(89,0)==null)
        check((1..6).map { NightSound.launch(it) }==listOf(26,21,22,22,22,9))
        for(icon in listOf("Hunt axe","Hunt blade","Ember","Frost","Storm","Bell pulse","Briar bloom","Stillwater","Fault line","Riptide","Nova")){
            val art=checkNotNull(nightButtonPixels(icon))
            check(art.size==256 && art.count { it!=0 }>22)
        }
        val ear=NightSound.Listener()
        val p=IntArray(28).apply { this[0]=0x574c4431; this[1]=16; this[2]=-24; this[3]=32 }
        fun listen(sid:Long,t:Long,prior:IntArray?=null)=ear.observe(sid,t,0.0,1.0,prior,p)
        check(listen(1,70)==null && listen(1,549)==null)
        val whale=checkNotNull(listen(1,550))
        check(whale==NightSound.Voice(24,2,.32f,-1.5f,1f,16) && whale.nativeId==140)
        for(kind in 1..43) check(whale.copy(species=kind).nativeId==(if(kind<4)24 else 124+kind))
        check(whale.copy(id=27).nativeId==27 && whale.copy(species=44).nativeId==24)
        check(listen(1,551)==null && listen(2,2000)==null)
        p[2]=500
        check(listen(2,2500)==null)
        p[14]=1; p[11]=3; p[16]=2
        val prior=p.copyOf()
        p[16]=1
        check(listen(2,2501,prior)?.id==27 && listen(2,2502,p)==null)
        val block=p.copyOf()
        p[5]=(1 shl 24) or (15 shl 27)
        check(listen(2,2503,block)?.id==23 && listen(2,2504,p)==null)
    }

    fun verifyMap() {
        NightWaypointChecks.verify()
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
        val card=checkNotNull(chart.card)
        val mid=card.ink.length/2
        check(card.ink[mid]=='5' && card.ink[mid-2]=='3' && card.ink[mid+2]=='2')
        check(card.ink[mid+3]=='0' && card.ink[mid+1+2*TrailCard.WIDTH]=='0')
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

    private fun verifyWarnings() {
        val shape=HashSet<Int>()
        val mark=LumenQuadBatch(54)
        val view=LumenQuadBatch(320,64)
        for(effect in 1..11) {
            val p=IntArray(28).apply {
                this[0]=0x574c4431; this[4]=180; this[6]=120; this[7]=if(effect%2==0) 4 else -4
                this[11]=1+effect%10; this[12]=117; this[13]=3; this[14]=1; this[15]=30
                this[17]=-7; this[18]=3; this[19]=effect; this[20]=2
            }
            val road=WaterRoad(IntArray(28),1L,p)
            for(u in floatArrayOf(15f,32f,61f)) {
                val cx=-6.5
                val cy=3.0
                val x=240f
                val y=202f
                val span=2.5f*u
                mark.clear()
                AttackWarningArt.draw(mark,effect,x,y,span,u,.75f,true)
                check(mark.count in 1..54 && mark.dropped==0)
                var hash=1
                for(i in 0 until mark.count) {
                    val a=i*16
                    val l=mark.floats[a];val r=mark.floats[a+2]
                    val t=mark.floats[a+1];val d=mark.floats[a+3]
                    check(l<r && l>=x-span && r<=x+span && t<d && d<y && t>=y-3f*u)
                    check(mark.flags[i]==LumenQuadBatch.FLAG_CRITICAL)
                    if(i<mark.count-6) for(j in 0..3) hash=31*hash+mark.floats[a+j].toBits()
                }
                if(u==32f) check(shape.add(hash)) // distinguishable without color
                fun render(state:Int):Boolean {
                    p[14]=state
                    val before=p.copyOf()
                    view.clear()
                    road.manifestation(view,x,y,cx,cy,u,1.0,1.0,59L)
                    check(p.contentEquals(before) && view.dropped==0)
                    // The production draw must include exactly the same fixed
                    // attack symbol, even after changing the weak-point socket.
                    fun lane(center:Float,half:Float)=(0 until view.count).any {
                        val j=it*16
                        view.flags[it]==LumenQuadBatch.FLAG_CRITICAL &&
                            view.floats[j]==center-half && view.floats[j+2]==center+half &&
                            view.floats[j+1]==y-1.8f*u && view.floats[j+3]==y
                    }
                    val warning=state==1 || state==2
                    check(lane(x,span)==warning)
                    check(lane(x+p[7]*u,.5f*u)==warning)
                    return (0..view.count-mark.count).any { start ->
                        (0 until mark.count).all { i ->
                            view.flags[start+i]==mark.flags[i] && (0..15).all { j ->
                                view.floats[(start+i)*16+j]==mark.floats[i*16+j]
                            }
                        }
                    }
                }
                check(render(1))
                p[2]+=64; p[3]-=32
                check(render(2))
                check(!render(3) && !render(4) && !render(5))
                // Windup affects the paired details, never the silhouette.
                view.clear()
                AttackWarningArt.draw(view,effect,x,y,span,u,0f,true)
                val firstAccent=(mark.count-6)*16
                check((0 until firstAccent).all { view.floats[it]==mark.floats[it] })
                check((firstAccent until mark.count*16).any { view.floats[it]!=mark.floats[it] })
                for(progress in listOf(0f,1f)) {
                    view.clear()
                    AttackWarningArt.draw(view,effect,x,y,span,u,progress,false)
                    check(view.count==mark.count)
                    if(progress==0f) view.floats.copyInto(mark.floats,0,0,mark.count*16)
                    else for(i in 0 until mark.count*16) check(view.floats[i]==mark.floats[i])
                }
                val tight=LumenQuadBatch(mark.count-7)
                AttackWarningArt.draw(tight,effect,x,y,span,u,.5f,true)
                check(tight.count==0 && tight.dropped==0)
            }
        }
        verifyWarningInk()
        println("HUNT_WARNING_PASS 11 silhouettes, fixed anchors, three scales, active states, reduced motion, 54 quads")
    }

    private fun verifyWarningInk() {
        // Tempest Scribe over open sky. Keep the socket far from the captured
        // lane and use the original frame limits, including the fallback art.
        val p=IntArray(28).apply {
            this[0]=0x574c4431; this[2]=144; this[3]=48; this[4]=180; this[6]=120
            this[11]=4; this[12]=117; this[13]=3; this[15]=30
            this[17]=-7; this[18]=3; this[20]=2
        }
        val road=WaterRoad(IntArray(28),1L,p)
        fun light(rgb:Int):Double {
            fun linear(s:Int):Double {
                val c=((rgb ushr s) and 255)/255.0
                return if(c<=.04045)c/12.92 else Math.pow((c+.055)/1.055,2.4)
            }
            return .2126*linear(16)+.7152*linear(8)+.0722*linear(0)+.05
        }
        for(effect in intArrayOf(6,1)) for(art in booleanArrayOf(false,true)) {
            p[19]=effect
            val limit=(if(effect==6) 98 else 109)-(if(art) 0 else 6)
            val b=LumenQuadBatch(limit)
            b.artReady=art
            fun sample(x:Float,y:Float):Int {
                for(i in b.count-1 downTo 0) {
                    val j=i*16
                    val f=b.floats
                    if(b.flags[i]!=LumenQuadBatch.FLAG_CRITICAL || x<f[j] || x>=f[j+2] ||
                        y<f[j+1] || y>=f[j+3]) continue
                    check(f[j+11]==1f && f[j+15]==1f)
                    fun channel(k:Int)=(f[j+k]*255f+.5f).toInt()
                    return (channel(8) shl 16) or (channel(9) shl 8) or channel(10)
                }
                error("Missing critical lane at $x, $y")
            }
            for(tick in longArrayOf(0L,59L)) for(state in 1..2) for(u in floatArrayOf(15f,27f,61f)) {
                p[14]=state
                b.clear()
                val x=200f
                val y=205f
                road.manifestation(b,x,y,-6.5,3.0,u,-6.5,2.28,tick)
                check(b.dropped==0 && b.count==limit)
                val rail=sample(x+u,y+.045f*u)
                val ink=sample(x+u,y+.09f*u+.5f)
                check(rail==(if(effect==6) 0x95e5f9 else 0xffb562))
                check(light(rail)/light(ink)>=7)
                // Android Lightning floor above/below, outer edge and Choir dusk.
                for(bg in intArrayOf(0x84ccd5,0x7cc3c9,0x73bdc6,0x778895,0x18152d))
                    check(maxOf(light(bg)/light(ink),light(rail)/light(bg))>=3)
                for(s in -1..1 step 2) {
                    val edge=x+s*2.5f*u
                    check(sample(edge,y-.5f*u)==rail)
                    check(sample(edge+s*(.06f*u+.5f),y-.5f*u)==ink)
                }
            }
        }
        println("HUNT_INK_PASS cyan and amber rails, sky and dusk, exact budgets, full and fallback art")
    }

    // Host-only filesystem exercise. Android instrumentation runs verify()
    // and never touches the host temporary directory.
    private fun verifyCardCache() {
        val clock=VisitClock(created=1234).add(4567,123).add(5678,100)
        check(clock.activeMs==223L && clock.last==5678L)
        check(VisitClock.read("classic/-42",clock.encode("classic/-42"))==clock)
        check(VisitClock.read("classic/42",clock.encode("classic/-42"))==VisitClock())
        check(VisitClock.read("classic/42","classic/42|0|-1|2")==VisitClock())
        check(clock.add(42,Long.MAX_VALUE)==clock)
        val root=java.nio.file.Files.createTempDirectory("vesper-stamp").toFile()
        val item=WorldListing(com.shamelessabyss.vesperwake.core.WorldSlot.ONE,"classic/-42","Cairn",false,101)
        try {
            val chart=NightChart()
            chart.observe(7,14,0.0,0.0,1,-8,-8,16,16,IntArray(256),null,null,null,null,
                emptyList(),null,null,Biome.LANTERNFEN,12f,10f)
            val card=checkNotNull(chart.card)
            check(!card.store(root,item,8,30) && !card.store(root,item,7,13))
            check(card.store(root,item,7,14))
            check(TrailCard.load(root,item.copy(name="New name"))?.ink==card.ink)
            check(TrailCard.load(root,item.copy(saved=102))==null)
            check(TrailCard.load(root,item.copy(binding="classic/-41"))==null)
            val file=checkNotNull(root.listFiles()).single()
            file.writeText(file.readText().dropLast(1))
            check(TrailCard.load(root,item)==null)
            check(file.delete())
            println("TRAIL_CARD_PASS session, tick, rename, restore, identity, fog, truncated cache")
        } finally { root.delete() }
    }

    fun verify() {
        HorizonSoundChecks.verify()
        SpanChecks.verify()
        TrailPoseChecks.verify()
        ZenithChecks.verify()
        SoundingChecks.verify()
        UnderstoryChecks.verify()
        RepriseChecks.verify()
        SkirlChecks.verify()
        RainpinChecks.verify()
        LastwickChecks.verify()
        ShearlightChecks.verify()
        SlipwakeChecks.verify()
        HighstepChecks.verify()
        WellriseChecks.verify()
        SnareChecks.verify()
        WingoverChecks.verify()
        ArcfallChecks.verify()
        GuardChecks.verify()
        SpindleChecks.verify()
        NeedleChecks.verify()
        HushbellChecks.verify()
        FordChecks.verify()
        ShorthaftChecks.verify()
        SporelightChecks.verify()
        AnvilChecks.verify()
        NightActionChecks.verify()
        verifyWarnings()
        NightSkyChecks.verify()
        val line=IntArray(28)
        line[0]=0x43524431;line[1]=-63171;line[2]=-1120
        line[3]=6200;line[4]=5400
        for(i in 1..11){line[4+i*2]=i*256;line[5+i*2]=i*384}
        line[17]+=300
        for(u in listOf(8f,28f,64f)) {
            val rope=LumenQuadBatch(76,16)
            check(!Mooring.draw(rope,line,-63172,-1120,0f,0f,0f,0f,u))
            check(Mooring.draw(rope,line,-63171,-1120,180f,300f,-3*u,-4.5f*u,u))
            check(rope.count in 12..60 && rope.dropped==0)
            val last=(rope.count-1)*16
            check(kotlin.math.abs((rope.floats[last]+rope.floats[last+2])*.5f-180f)<.001f)
            check(kotlin.math.abs((rope.floats[last+1]+rope.floats[last+3])*.5f-300f)<.001f)
        }
        line[6]=Int.MIN_VALUE
        check(!Mooring.accepts(line,-63171,-1120))
        println("CORD_PASS signed anchor, fold scales, slack, bad coordinate, endpoint and HUD reserve")
        NightLoadoutChecks.verify()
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
        val actions=listOf("Jump","Guard","Use","Hook","Mount","Ward","Interact","Pause","Survey","Pack","Craft","Journal")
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
        val masks=listOf(setOf(1,2,13,14,15,16,23,26,27,28),setOf(3,4,5),setOf(6),setOf(7),setOf(8,22),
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
                    if(id>25) {
                        words[intArrayOf(14,19,22)[id-26]]=(if(id==active)0xe9 else 0xa9) shl 24
                        continue
                    }
                    words[id+2]=(active shl 17) or (if(id==active)65536 else 0) or (amount shl 8)
                }
            }
            return words
        }
        val legacy=page(1).apply { this[14]=0;this[19]=0;this[22]=0 }
        check(NightEquipment.from(legacy)?.patterns?.size==25)
        check(NightEquipment.from(page(27,6).apply { this[14]=0 })==null)
        check(NightEquipment.from(page(28,6))==null)
        check(NightEquipment.from(page(27,6))?.worn(WornSlot.HAND)?.id==27)
        FieldnotesChecks.verify(page(15))
        CindercombChecks.verify()
        ForgeQuoteChecks.verify()
        StormglassChecks.verify()
        VelvetdeepChecks.verify()
        EchohoverChecks.verify()
        BelfryChecks.verify()
        KnellArtChecks.verify()
        ChorusglassChecks.verify()
        WindrunnerChecks.verify()
        KestrelChecks.verify()
        BellvaultChecks.verify()
        BridleChecks.verify()
        check(kitListings(page(26),"",4).size==10)
        check(kitListings(page(27),"Reed Regent",5).single().id==27)
        val old=page(1,3,6,7,22,9,10,24,21)
        val book=checkNotNull(NightEquipment.from(old))
        check(book.patterns.size==28 && !book.reserveOffhand())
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
