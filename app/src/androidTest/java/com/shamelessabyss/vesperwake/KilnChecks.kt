// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object KilnChecks {
    // Native Small Unified 106 at the western cliff after mining both shoulders.
    fun frame()=intArrayOf(0x4b494c31,825590237,2,268,0,270,0,1,33,-31,45,0,4,5,3,0,98,0,
        16912650,17049094,17183240,33633308,0,4,0,2,3,0)
    private fun gatehouses() {
        val fire=IntArray(28)
        intArrayOf(0x46495231,1,0,1,91,-2,0,2,35,1).copyInto(fire)
        val page=IntArray(28)
        intArrayOf(0x47415431,1,91,-2,-1,0,2,511,0,3).copyInto(page)
        val gate=checkNotNull(WayfirePage.decode(fire,page))
        check(gate.rooms.single().center==88 && gate.hint(false)!!.contains("Keeper"))
        check(!GatehousePaint.window(gate.rooms,88,-3))
        check(GatehousePaint.window(gate.rooms,88,-4) && GatehousePaint.window(gate.rooms,87,-3))
        check(GatehousePaint.window(emptyList(),88,-3))
        val bearing=gate.bearings.single()
        check(bearing.x==88 && bearing.y== -3 && bearing.title.endsWith("Kiln"))
        val blueprint=page.copyOf().apply {this[7]=0;this[9]=1}
        check(WayfirePage.decode(fire,blueprint)!!.bearings.single().title.startsWith("Repair"))
        val r=WayfireReader()
        var reads=0
        fun sample(t:Long,epoch:Long,canRead:Boolean=true)=r.sample(5,t,epoch,{
            reads++
            page.copyInto(it)
            canRead
        }){fire.copyInto(it);true}
        val lit=sample(0,1)
        check(lit!=null && sample(5,1)===lit && reads==1)
        check(sample(6,1)===lit && reads==2)
        page[9]=2
        val outside=checkNotNull(sample(6,2))
        check(outside.rooms.single().service==2 && outside.bearings.single()==bearing)
        check(sample(12,2,false)?.rooms?.isEmpty()==true)
        page[9]=3
        r.invalidate()
        check(sample(12,2)?.rooms?.single()?.service==3)
        for((at,bad) in listOf(0 to 0,1 to 4,2 to 92,3 to 1,4 to 0,5 to 1,6 to 1,
                7 to 512,7 to 510,8 to 1,8 to 16,9 to 1,9 to 5)) {
            val broken=page.copyOf().apply { this[at]=bad }
            check(WayfirePage.decode(fire,broken)!!.rooms.isEmpty())
        }
        val home=page.copyOf().apply { this[26]=1 }
        val homePage=checkNotNull(WayfirePage.decode(fire,home))
        check(homePage.rooms.single().hearthward && homePage.rooms.single().hint!!.contains("80"))
        check(homePage.bearings.any { it.title.contains("Home") })
        for(bad in listOf(-1,2,3,8)) {
            check(Gatehouse.read(home.copyOf().apply { this[26]=bad },gate.sites).isEmpty())
        }
        val damaged=page.copyOf().apply {this[8]=8;this[9]=1}
        check(Gatehouse.read(damaged.copyOf().apply { this[26]=1 },emptyList()).isEmpty())
        check(Gatehouse.read(page,emptyList()).isEmpty())
        check(Gatehouse.read(damaged,gate.sites).isEmpty())
        check(Gatehouse.read(damaged,emptyList()).single().hint!!.contains("arch"))
        val rates=frame().apply {this[27]=1}
        check(WayfireKiln.read(rates)?.keeper==true)
        check(WayfireKiln.read(rates.apply{this[27]=2})==null)
        // Every subset of already fitted panels and weights. Preserve the
        // empty slots in the plan so asymmetric repairs land on the same bays.
        for(bits in 0..511) {
            val room=Gatehouse(91,-2,-1,0,2,bits,0,if(bits==511)2 else 1)
            val window=checkNotNull(BuildWindow.read(listOf(room)){ n ->
                if(n!=112 && n !in 192..212)return@read null
                IntArray(28).apply {
                    this[0]=BuildWindow.TAG;this[1]=19
                    if(n==112){
                        this[3]=278;this[6]=3;this[9]=6;this[10]=76;this[11]=-13
                    }else{
                        this[2]=n-192
                        val row=10-this[2]
                        if(row in 0..2)for(col in 0..2){
                            if(bits and (1 shl (3*row+col))!=0)this[14+col]=if(row==2)3 else 256
                        }
                    }
                }
            })
            val pattern=room.parts(window)
            if(bits==511){check(pattern==null);continue}
            checkNotNull(pattern)
            val placed=window.preview(window.plan(pattern,87,-5))
            check(placed.words.size==9-bits.countOneBits() && placed.matched==0)
            check(placed.counts.contentEquals(pattern.cost()))
            check(placed.counts[6]==6-(bits and 63).countOneBits())
            check(placed.counts[3]==3-(bits shr 6).countOneBits())
        }
        val district=(0..2).map{Gatehouse(71+it*20,-2,-1,it,2,511,0,2)}
        for(space in 0..102) {
            val b=LumenQuadBatch(512,128)
            GatehousePaint.draw(b,district,88.0,-2.0,640f,180f,20f,12,true,space)
            check(b.count<=space && b.dropped==0 && b.canFitScene(128))
            if(space>=36)check(b.count>=30)
        }
        for(kind in 0..2)for(hand in intArrayOf(-1,1))for(service in 0..4){
            val room=Gatehouse(91,-2,hand,kind,if(service==0)0 else 2,if(service<2)0 else 511,0,service)
            fun paint(space:Int,cam:Double=91.0):Int {
                val b=LumenQuadBatch(128+space+64,64)
                GatehousePaint.draw(b,listOf(room),cam,-2.0,240f,180f,24f,43,true)
                check(b.dropped==0 && b.canFitScene(128))
                return b.count
            }
            check(paint(11)==0 && paint(12) in 5..12 && paint(34) in 10..34 && paint(34,111.0)==0)
        }
    }
    private fun skyline() {
        val room=Gatehouse(91,-2,-1,0,2,511,0,2)
        fun paint(g:Gatehouse,d:Double,limit:Int=12,home:Int?=null,
                  player:Double=g.center+.5-d,half:Float=12f):LumenQuadBatch {
            val b=LumenQuadBatch(224,64)
            GatehousePaint.draw(b,listOf(g),g.center+.5-d,-2.0,half*20f,180f,20f,
                174,true,limit,player,.65f,true,home)
            check(b.dropped==0 && b.count<=limit && b.canFitScene(128))
            return b
        }
        for(side in listOf(-1,1))for(half in listOf(7f,12f,21f,32f,37f)) {
            var last=0f
            var lit=0
            for(n in 1..180) {
                val d=side*n/4.0
                if(kotlin.math.abs(d)<=half+2)continue
                val b=paint(room,d,half=half)
                if(b.count==0)continue
                check(b.count==12 && kotlin.math.abs(d)<45 && kotlin.math.abs(d)>half+(if(d*room.hand>0)5.2f else 2f))
                val bx=(b.floats[0]+b.floats[2])*.5f
                val dist=side*(bx-half*20f)
                check(dist>last)
                for(i in 0 until b.count) {
                    val offset=i*16
                    check(b.floats[offset]>=0 && b.floats[offset+2]<=half*40f)
                    check(b.floats[offset+11]>=.01f)
                }
                val back=paint(room,d,half=half)
                check(b.floats.contentEquals(back.floats))
                last=dist
                lit++
            }
            check(lit>=10)
        }
        for(hand in listOf(-1,1)) {
            val approach=Gatehouse(91,-2,hand,0,2,511,0,2)
            check(paint(approach,-16.0*hand).count==12)
            check(paint(approach,16.0*hand).count==0)
            check(paint(approach,43.25*hand,half=37f).floats[11]>.7f)
            check(paint(approach,-43.25*hand,half=37f).floats[11]>.1f)
        }
        for(side in listOf(-1,1))for(limit in 12..34){
            val b=paint(room,side*18.0,limit,half=20f)
            check(b.count in 12..limit && b.floats[3]==180f)
            check(b.floats[2]-b.floats[0]==60f)
        }
        val tight=LumenQuadBatch(204,64)
        GatehousePaint.draw(tight,listOf(Gatehouse(48,0,-1,0,2,511,0,2),
            Gatehouse(80,0,1,1,2,511,0,2)),78.5,0.0,240f,180f,20f,0L,false,102,78.5)
        check(tight.count==10 && tight.floats[0]>240 && tight.canFitScene(128))
        check(paint(room,31.0,11).count==0 && paint(room,31.0,home=88).count==0)
        check(paint(room,31.0,player=90.0).count==0 && paint(room,46.0).count==0)
        val designs=(0..2).map {
            val g=Gatehouse(91,-2,-1,it,2,511,0,2)
            paint(g,30.0).floats.filterIndexed { i,_ -> i%16<4 }
        }
        check(designs.distinct().size==3)
        for(service in intArrayOf(0,1,3,4)){
            check(paint(Gatehouse(91,-2,-1,1,2,511,0,service),30.0).count==0)
        }
    }

    fun verify() {
        skyline()
        gatehouses()
        GuildTimberChecks.verify()
        KeepPaintChecks.verify()
        KeeperLetterChecks.verify()
        val p=frame()
        val q=checkNotNull(WayfireKiln.read(p))
        check(q.offers[0].result=="Restored 2 HP")
        check(q.offers[1].reason=="Gather more earth")
        check(q.offers[2].price=="2 stone  +  8 copper")
        check(q.offers[3].reason=="Light 2 wayfires to unlock")
        check(q.offers.filter{it.verb!=0}.map{it.verb}==listOf(268,270))
        p[10]=-1;p[11]=1
        check(WayfireKiln.read(p)?.coins==8589934591L && q.coins==45L)
        check(WayfireKiln.read(p.copyOf(27))==null)
        for((i,v) in listOf(0 to 0,1 to -1,2 to -1,3 to 269,4 to 269,5 to 0,7 to 0,11 to -1,
                12 to -1,16 to 0,17 to 61,19 to 0,23 to 0,26 to 4)) {
            check(WayfireKiln.read(p.copyOf().apply {this[i]=v})==null)
        }
    }
}