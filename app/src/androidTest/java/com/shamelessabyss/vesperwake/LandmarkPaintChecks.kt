// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** Repeatable camera replay through the same quad path as the field. No world or device mutation. */
internal object LandmarkPaintChecks {
    private fun homestead() {
        val win=HomesteadWindow()
        var polls=0
        val frame=IntArray(28).apply {
            this[0]=0x484f4d31
            this[1]=-74;this[2]=13;this[3]=6;this[4]=4
            this[10]=3;this[11]=5;this[12]=4;this[13]=3 or (4 shl 4)
        }
        fun read(tick:Long,session:Long=81,rev:Long=3)=win.sample(session,tick,rev) {
            frame.copyInto(it);polls++;true
        }
        val a=checkNotNull(read(60))
        check(a.boards==4 && a.roof[6]==5 && a.lamps[8]==4 && a.x<0)
        repeat(120){check(read(60+it/10L)===a)}
        check(polls==1 && read(72)===a && polls==2)
        frame[13]=3
        val b=checkNotNull(read(72,rev=4))
        check(b!==a && b.lamps.all{it==0} && a.lamps[8]==4)
        frame[11]=0
        check(read(73,rev=5)==null)
        frame[11]=3
        check(read(4)!=null)
        check(win.sample(82,4,3){false}==null)
        for((i,v) in listOf(0 to 0,3 to 9,4 to 7,7 to 13,9 to (13 shl 4),18 to 1)) {
            val keep=frame[i];frame[i]=v
            check(read(4,90+i.toLong())==null)
            frame[i]=keep
        }
        check(a.bankOffset==0 && a.bankStage==0)
        frame[18]=HomesteadWindow.BANK
        frame[19]=-6
        val quiet=checkNotNull(read(100))
        check(quiet.bankOffset== -6 && quiet.bankStage==0)
        frame[20]=1
        check(read(111)===quiet)
        val watch=checkNotNull(read(112))
        frame[20]=2
        check(watch.bankStage==1 && read(114)===watch && read(115)?.bankStage==2)
        frame[20]=0
        win.accepted(170)
        check(read(115)?.bankStage==0)
        frame[20]=1
        win.accepted(169)
        val before=polls
        repeat(3){check(read(115)?.bankStage==1)}
        check(polls==before+1)
        frame[20]=2
        frame[19]=2
        check(read(115,rev=4)?.bankOffset==2)
        for((i,v) in listOf(4 to 0,18 to 0,19 to 1,19 to -7,19 to Int.MIN_VALUE,
            20 to 3,20 to -1,21 to 1,27 to 1)) {
            val keep=frame[i];frame[i]=v
            check(read(119)==null)
            frame[i]=keep
            check(read(120,rev=4)!=null)
        }
        frame.fill(0,18)
        check(read(120,rev=5)?.bankOffset==0)
        frame[12]=3
        frame[4]=3
        frame[21]=HomesteadWindow.ROOST
        val nest=checkNotNull(read(121,rev=6))
        check(nest.roost==1)
        frame[4]=2;frame[21]=0
        win.accepted(124)
        check(read(121,rev=6)===nest)
        for((outgoing,incoming) in listOf(133 to 132,135 to 134,219 to 218)) {
            win.accepted(outgoing)
            val quietRoof=checkNotNull(read(121,rev=6))
            check(quietRoof.roost==0 && quietRoof.boards==2)
            frame[4]=3;frame[21]=HomesteadWindow.ROOST
            win.accepted(incoming)
            check(read(121,rev=6)?.roost==1)
            frame[4]=2;frame[21]=0
        }
        frame[4]=3;frame[21]=HomesteadWindow.ROOST
        val returned=checkNotNull(read(121,rev=6))
        frame[22]=1
        check(read(123,rev=6)===returned && read(124,rev=6)?.roost==2)
        frame[18]=HomesteadWindow.BANK;frame[19]=4;frame[20]=2
        val both=checkNotNull(read(125,rev=7))
        check(both.roost==2 && both.bankStage==2 && both.bankOffset==4)
        for((i,v) in listOf(4 to 2,21 to 0,21 to -1,22 to 2,22 to -1,23 to 1,27 to 1)) {
            val keep=frame[i];frame[i]=v
            check(read(125,rev=8)==null)
            frame[i]=keep
            check(read(125,rev=7)?.roost==2)
        }
        frame.fill(0,21)
        val bare=checkNotNull(read(0,session=82,rev=9))
        check(bare.roost==0 && bare.bankStage==2 && nest.roost==1)
    }

    // At contact the camera centres the site at (480,288), six pixels
    // per architectural unit. Read just the thatch, excluding the crane
    // to the right and the six pennant quads. Ignore deck height and dye.
    private fun reedOutline(b:LumenQuadBatch,v:Int):List<Float> {
        val rows=ArrayList<Float>(16)
        val eave=288f-6f*(4+(v and 3)+9)
        for(row in 0..7) {
            val y=eave-6f*(row+.5f)
            var west=Float.POSITIVE_INFINITY
            var east=Float.NEGATIVE_INFINITY
            for(j in 0 until b.count-6) {
                val p=j*16
                val f=b.floats
                if(f[p+1]>y || f[p+3]<=y || f[p]>=504f)continue
                west=minOf(west,f[p])
                east=maxOf(east,minOf(504f,f[p+2]))
            }
            check(west>=396f && west<east)
            if(row==0)check(west==396f && east==504f)
            if(row==7)check(west<=444f && east>=450f) // Flag staff rests on the ridge.
            rows.add(west)
            rows.add(east)
        }
        return rows
    }

    // Compare the roof above the lintel, normalized for each gate height.
    // Ignore colour, flag and all work below the roof line, including lamps.
    private fun crown(b:LumenQuadBatch,v:Int,lit:Boolean):List<Long> {
        val f=b.floats
        val lintel=288f-6f*(12+(v and 3))
        val silhouette=LongArray(24)
        var bowls=0
        for(i in 0 until b.count-6) {
            val p=i*16
            check(f[p+3]<=288f && f[p+1]>=36f && f[p]>=375f && f[p+2]<=585f)
            if(f[p+3]>lintel) {
                check(f[p+2]<=444f || f[p]>=516f) // Three clear columns over the shaft.
                if(f[p+1]==lintel+12 && f[p+3]==lintel+30 &&
                    f[p+9]>f[p+8] && f[p+10]>f[p+8]) {
                    if(f[p]==390f)bowls=bowls or 1
                    if(f[p]==558f)bowls=bowls or 2
                }
                continue
            }
            for(row in silhouette.indices) {
                val y=lintel-(row+4.5f)*6
                if(y<f[p+1] || y>=f[p+3])continue
                for(x in 0..33) {
                    val center=480f+(x-16.5f)*6
                    if(center>=f[p] && center<f[p+2])silhouette[row]=silhouette[row] or (1L shl x)
                }
            }
        }
        check(bowls==if(lit)3 else 0)
        return silhouette.toList()
    }

    // Read the emitted geometry in quarter tiles, excluding the pennant.
    // TRL1 centres its right pier at +1.2 tiles and its sounding light at
    // (0,2.22) with a .56-tile halo and three guide bars underneath.
    private fun hoist(b:LumenQuadBatch,v:Int):Float {
        val beam=21f+(v and 3)
        var post=false
        var brace=false
        var collar=false
        var lip=Float.NaN
        var cable=Float.NaN
        for(i in 0 until b.count-6) {
            val p=i*16
            val f=b.floats
            val left=(f[p]-480f)/6f
            val right=(f[p+2]-480f)/6f
            val top=(288f-f[p+1])/6f
            val bottom=(288f-f[p+3])/6f
            check(bottom>=0f && bottom<top && left<right)
            check(right<=-2.25f || left>=2.25f || bottom>=11.25f || top<=6f)
            if(left<=4.8f && right>=4.8f && bottom==0f && top==beam)post=true
            if(left<3.5f && right>=4.8f && bottom==15f && top>=17f)brace=true
            if(left<=0f && right>=4.8f && bottom<15f && top>=3.98f*4f)collar=true
            // Keep both the column and its collars out of the full lift lane.
            if(bottom<18f && left<6f)check(right<6f)
            if(left==6f && right==13f)lip=bottom
            if(left>9f && right<10f && top==beam)cable=bottom
        }
        check(post && brace && collar && cable==lip+2f && lip in 10f..15f)
        return lip
    }

    fun verify() {
        homestead()
        BankwatchChecks.verify()
        RuskChecks.verify()
        val b = LumenQuadBatch(512)
        val spring = HorizonMark(2,0,0,2,false,false,0)

        fun frame(mark:HorizonMark, distance:Double=0.0, clock:Long=0, budget:Int=8192,
                  rain:Boolean=false, day:Float=1f, mx:Float=480f, my:Float=270f, u:Float=24f, turning:Boolean=false, peek:Double=0.0):Int {
            b.clear()
            LandmarkPaint.draw(b,listOf(mark),mx,my,mark.x+.5-distance,mark.y-.75,u,clock,day,rain,budget,turning,mark.x+.5-distance-peek)
            check(b.attempted==b.count && b.dropped==0 && b.criticalDrops==0)
            return b.count
        }
        fun hash(end:Int=b.count):Int {
            var result = 1
            for (j in 0 until end*16) result = result*31+b.floats[j].toRawBits()
            return result
        }
        // The six final pennant records identify the same point at every LOD.
        fun flagX() = b.floats[(b.count-4)*16]
        fun opacity() = b.floats[(b.count-4)*16+11]
        check(frame(spring,128.0)==0 && frame(spring,-128.0)==0)
        check(frame(spring,121.0,peek=7.0)==0)
        frame(spring,122.0)
        val faint = opacity()
        frame(spring,116.0)
        val half = opacity()
        frame(spring,104.0)
        check(faint>0f && faint<half && half<opacity() && opacity()>.8f)

        // Dress a real sheet, then prove failed installs cannot partially
        // replace its poses. The journal and fallback keep plain pennants.
        val sheet=TrailSheet.rgba(IntArray(TrailSheet.WIDTH*TrailSheet.HEIGHT))
        check(GroundCover.install(sheet))
        check(SignalCloth.install(sheet))
        val woven=sheet.contentHashCode()
        check(!SignalCloth.install(sheet) && sheet.contentHashCode()==woven)
        val emblems=HashSet<Int>()
        for(slot in 0..8) {
            val place=HorizonMark(slot,0,0,slot%8,false,false,0)
            for(tier in intArrayOf(800,1600,2048)) {
                b.signalClothReady=false
                val count=frame(place,budget=tier)
                val old=b.floats.copyOf(count*16)
                b.signalClothReady=true
                check(frame(place,budget=tier)==count)
                for(i in old.indices)if(i<(count-4)*16 || i%16 !in 4..7)
                    check(old[i]==b.floats[i])
                var device=1
                for(j in count-4 until count) {
                    check(b.flags[j]==LumenQuadBatch.TEX_SURVEYOR)
                    val i=j*16
                    val x0=(b.floats[i+4]*TrailSheet.WIDTH+.5f).toInt()
                    val y0=(b.floats[i+5]*TrailSheet.HEIGHT+.5f).toInt()
                    val x1=(b.floats[i+6]*TrailSheet.WIDTH+.5f).toInt()
                    val y1=(b.floats[i+7]*TrailSheet.HEIGHT+.5f).toInt()
                    check(x0>=GroundCover.endX+2 && x1<=TrailSheet.WIDTH-2)
                    check(y0>=GroundCover.Y+2 && y1<=TrailSheet.HEIGHT-2)
                    for(y in y0 until y1)for(x in x0 until x1) {
                        val p=(y*TrailSheet.WIDTH+x)*4
                        if(j<count-2)check(sheet[p+3].toInt()==-1)
                        device=31*device+sheet[p]
                    }
                }
                if(tier==800)check(emblems.add(device))else check(device in emblems)
            }
        }
        // A beam takes the place of one plain quad. In particular, every
        // point of the working crane still has its original moving bounds.
        val cuts=HashSet<Pair<Int,Int>>()
        for(slot in 0..8)for(tier in intArrayOf(800,1600,2048))for(v in 0..7) {
            val place=HorizonMark(slot,0,0,v,true,v%2==0,0)
            b.joineryReady=false
            val n=frame(place,clock=v*47L,budget=tier,rain=v%3==0)
            val bare=b.floats.copyOf(n*16)
            val flags=b.flags.copyOf(n)
            b.joineryReady=true
            check(frame(place,clock=v*47L,budget=tier,rain=v%3==0)==n)
            var carved=0
            for(j in 0 until n) {
                val i=j*16
                val change=b.flags[j]!=flags[j]
                for(f in 0..15)if(!change || f !in 4..7)check(b.floats[i+f]==bare[i+f])
                if(!change)continue
                check(flags[j]==0 && b.flags[j]==LumenQuadBatch.TEX_SURVEYOR && j<n-4)
                val x0=(b.floats[i+4]*TrailSheet.WIDTH+.5f).toInt()
                val y0=(b.floats[i+5]*TrailSheet.HEIGHT+.5f).toInt()
                val x1=(b.floats[i+6]*TrailSheet.WIDTH+.5f).toInt()
                val y1=(b.floats[i+7]*TrailSheet.HEIGHT+.5f).toInt()
                check(x0>=1892 && x1<=1948 && y0>=494 && y1<=514 && x1>x0 && y1>y0)
                if(cuts.add(x0 to y0)) {
                    var dark=255
                    var bright=0
                    for(y in y0-1..y1)for(x in x0-1..x1) {
                        val p=(y*TrailSheet.WIDTH+x)*4
                        if(x in x0 until x1 && y in y0 until y1) {
                            check(sheet[p+3].toInt()==-1)
                            val value=sheet[p].toInt() and 255
                            dark=minOf(dark,value)
                            bright=maxOf(bright,value)
                        } else check(sheet[p+3].toInt()==0)
                    }
                    check(bright-dark>=100)
                }
                carved++
            }
            check(carved>0) { "Uncarved landmark $slot / $tier / $v" }
        }
        check(cuts.size==6)
        b.joineryReady=false
        b.signalClothReady=false
        val forms = HashSet<Int>()
        for (slot in 0..8) {
            val variants = HashSet<Int>()
            for (v in 0..7) {
                val place = HorizonMark(slot,-4001,211,v,false,false,0)
                frame(place,budget=800)
                if (v==0) forms.add(hash())
                variants.add(hash())
                for (tier in intArrayOf(800,1600,2048,4096,8192)) {
                    val max = when(tier){800->44;1600->66;else->96}
                    for (d in doubleArrayOf(0.0,8.5,24.0,70.0,87.0,108.0)) {
                        val cost = frame(place.copy(socket=-1),d,budget=tier)
                        check(cost in 1..max) { "slot $slot v$v at $d, $tier emitted $cost" }
                    }
                }
                // A close camera can crop a tall tower without hiding its pennant.
                frame(place,mx=420f,my=156f,u=38f)
                check(b.floats[(b.count-4)*16+1]>=0)
                val red = (b.count-4)*16+8
                check(b.floats[red]>b.floats[red+1] && b.floats[red+16]<b.floats[red+17])
            }
            check(variants.size==8) { "indistinguishable seed forms in slot $slot" }
        }
        check(forms.size==9)
        for(v in 0..7)for(tier in intArrayOf(800,1600,2048)) {
            val shaft=spring.copy(slot=7,variant=v,known=true)
            frame(shaft,budget=tier)
            val bare=hash(b.count-6)
            val pole=flagX()
            check(hoist(b,v)==10f)
            frame(shaft,clock=90,budget=tier)
            check(hoist(b,v)==10f && hash(b.count-6)==bare)
            frame(shaft.copy(known=false,restored=true),budget=tier)
            check(hoist(b,v)==10f)
            val braced=shaft.copy(restored=true)
            for((tick,level) in listOf(0L to 15f,90L to 13f,180L to 11f,270L to 13f,360L to 15f)) {
                frame(braced,clock=tick,budget=tier)
                check(flagX()==pole && hoist(b,v)==level)
            }
            // A frozen clock parks the working hoist. Dismantling resets it.
            frame(braced,budget=tier)
            check(hoist(b,v)==15f)
            frame(shaft,budget=tier)
            check(hash(b.count-6)==bare)
        }
        val reeds=HashSet<List<Float>>()
        for(v in 0..7) {
            val supper=spring.copy(slot=3,variant=v)
            check(frame(supper,budget=800)==28 && flagX()==450f)
            val outline=reedOutline(b,v)
            check(reeds.add(outline))
            check(frame(supper,budget=1600)==41 && reedOutline(b,v)==outline)
            check(frame(supper,budget=2048)==66 && reedOutline(b,v)==outline)
            val still=hash(b.count-6)
            check(frame(supper,clock=36)==66 && hash(b.count-6)!=still)
            check(frame(supper)==66 && hash(b.count-6)==still)
            check(frame(supper.copy(known=true,restored=true,home=true),rain=true,clock=36)==66)
            check(reedOutline(b,v)==outline && flagX()==450f)
        }
        val bank=spring.copy(slot=3,known=true,socket=1)
        check(bank.account().contains("east") && bank.account().contains("draws fish"))
        check(bank.copy(socket=-1).account().contains("west"))
        check(!bank.copy(socket=0).account().contains("draws fish"))
        val welcome=bank.copy(restored=true)
        check("half the time" in welcome.account() && "60 health" in welcome.account())
        check("half the time" !in welcome.forPage(false).account())
        check("half the time" !in welcome.copy(slot=4).account())
        val chapel=HorizonMark(1,267,-6,0,false,false,0)
        check(chapel.account()==chapel.clue.note)
        check(chapel.copy(known=true).account().contains("gold brackets"))
        check(chapel.copy(known=true,restored=true).account().contains("60 health"))
        val crowns=HashSet<List<Long>>()
        for(v in 0..7) {
            val gate=chapel.copy(known=true,variant=v)
            frame(gate,budget=800)
            val profile=crown(b,v,false)
            check(crowns.add(profile))
            for(tier in intArrayOf(800,1600,2048)) {
                frame(gate,budget=tier)
                val idle=hash(b.count-6)
                check(crown(b,v,false)==profile)
                frame(gate,clock=60,budget=tier)
                check(hash(b.count-6)==idle)
                val twin=gate.copy(restored=true)
                frame(twin,budget=tier)
                val parked=hash(b.count-6)
                check(crown(b,v,true)==profile)
                frame(twin,clock=60,budget=tier)
                val lifted=hash(b.count-6)
                check(parked!=lifted && crown(b,v,true)==profile)
                frame(twin,clock=180,budget=tier)
                check(lifted!=hash(b.count-6) && crown(b,v,true)==profile)
                frame(twin,clock=240,budget=tier)
                check(hash(b.count-6)==parked)
                frame(twin,budget=tier)
                check(hash(b.count-6)==parked)
                frame(chapel.copy(variant=v,restored=true),budget=tier)
                check(crown(b,v,false)==profile)
                frame(gate,budget=tier)
                check(hash(b.count-6)==idle)
            }
        }
        for(tier in listOf(800,1600,2048,4096,8192))for(v in 0..7)for(dx in listOf(0.0,-46.0,107.0)){
            val temple=chapel.copy(known=true,variant=v)
            val old=frame(temple,dx,budget=tier)
            val center=flagX()
            val baseline=hash()
            val cost=frame(temple.copy(restored=true),dx,budget=tier)
            check(cost in old+2..LandmarkPaint.reservation(1,tier) && center==flagX() && baseline!=hash())
            frame(temple,dx,budget=tier)
            check(baseline==hash())
        }

        // Inspect the actual gear body independently of the wind at the flag tip.
        frame(spring)
        val idle = hash(b.count-6)
        val still = hash()
        frame(spring,clock=23)
        check(hash(b.count-6)==idle && hash()!=still)
        val repaired = spring.copy(known=true,restored=true)
        frame(repaired)
        val shut = hash(b.count-6)
        frame(repaired,clock=23)
        check(hash(b.count-6)==shut)
        frame(repaired,turning=true)
        val running = hash(b.count-6)
        frame(repaired,clock=23,turning=true)
        check(hash(b.count-6)!=running)
        for(region in 1..24) {
            val packet=IntArray(28).apply { this[10]=region; this[27]=0x54524c31 }
            val river=IntArray(28).apply { this[0]=RootsPanel.QUERY; this[9]=1; this[14]=30 }
            val road=WaterRoad(packet,19,scenery=RootsPanel(0,IntArray(28),IntArray(0),IntArray(0),river))
            check(road.wheelRunning)
            river[14]=0
            check(!road.wheelRunning)
            check(road.surfaceVisible(0.0)==(region<=8))
            if(region>=21)check(!road.surfaceVisible(16.0))
        }
        frame(spring,rain=true)
        check(hash()!=still)
        frame(spring,day=0f)
        check(hash()!=still)
        frame(spring)
        check(hash()==still) // no history or clock leakage after a different world

        for (side in intArrayOf(-1,1)) {
            // The socket frame outlines exactly one cell on the integer grid.
            val slot = spring.copy(slot=3,x=-748,y=-57,socket=side)
            val n = frame(slot,2.25)
            val a = (n-5)*16
            val left = 480f+(2.25f+2*side-.5f)*24f
            val top = 270f+(.75f-4f)*24f
            check(b.floats[a]==left && b.floats[a+1]==top && b.floats[a+2]==left+24)
            check(b.floats[a+19]==top+24)
            val footing=(n-1)*16
            check(abs((b.floats[footing]+b.floats[footing+2])*.5f-(480f+2.25f*24))<.001f)
            check(abs(b.floats[footing+3]-(270f+.75f*24))<.001f)
            check(frame(slot.copy(socket=0),2.25)==n-5)
            val repairedCount = frame(slot.copy(restored=true),2.25)
            val repairedFrame = hash(b.count-1)
            check(frame(slot.copy(socket=0,restored=true),2.25)==repairedCount-1 && hash()==repairedFrame)
        }

        // Cross the exact physical handoff in both directions on three displays.
        for (width in intArrayOf(360,880,1490)) {
            val mx = width/2f
            val path = FloatArray(1009)
            for (i in path.indices) {
                frame(spring,126.0-i*.25,mx=mx)
                val x = flagX()
                if(i>0) check(abs(x-path[i-1])<=7f && x<=path[i-1]+.001f) { "$width #$i at $x from ${path[i-1]}" }
                if(abs(504-i)<=12) check(abs(x-(mx+(504-i)*6-42))<.001f)
                path[i] = x
            }
            for (i in path.lastIndex downTo 0 step 8) {
                frame(spring,126.0-i*.25,mx=mx)
                check(flagX()==path[i])
            }
        }
        val fen = spring.copy(slot=3)
        val road = spring.copy(slot=8,x=10)
        b.clear()
        LandmarkPaint.draw(b,listOf(fen,road),480f,270f,-79.5,-.75,24f,0,1f,false,800)
        val together = hash()
        val last = flagX()
        val nearCount = frame(fen,80.0,budget=800)
        b.clear()
        LandmarkPaint.draw(b,listOf(road,fen),480f,270f,-79.5,-.75,24f,0,1f,false,800)
        check(hash()==together && b.floats[(b.count-nearCount-4)*16]-last>30f)

        val sites = List(9) { spring.copy(slot=it,x=23*it-80,socket=1) }
        b.clear()
        LandmarkPaint.draw(b,sites,480f,270f,0.0,-.75,24f,0,1f,false,8192)
        check(b.count in 180..396 && b.dropped==0)
        val narrow = LumenQuadBatch(64,20)
        narrow.holdForLater(1)
        LandmarkPaint.draw(narrow,sites,480f,270f,0.0,-.75,24f,0,1f,false,8192)
        check(narrow.count==0 && narrow.attempted==0)
        narrow.clear()
        LandmarkPaint.draw(narrow,sites,480f,270f,0.0,-.75,24f,0,1f,false,8192)
        val left = narrow.count
        check(left==frame(sites[3],-10.5,budget=800) && narrow.dropped==0)
        for (i in 0 until left*16) check(narrow.floats[i]==b.floats[i])
    }
}
