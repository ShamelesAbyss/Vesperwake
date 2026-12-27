// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** The registered guild room is still a paid, walkable three-tile house. */
internal object KeepPaintChecks {
    fun verify() {
        val b=LumenQuadBatch(512,64)
        fun read(kind:Int,hand:Int,service:Int,registered:Boolean):Gatehouse {
            val page=IntArray(28)
            intArrayOf(0x47415431,1,91,-2,hand,kind,2,511,0,service).copyInto(page)
            if(registered)page[26]=1
            return Gatehouse.read(page,listOf(Wayfire(91,-2,kind,2))).single()
        }
        // One pixel per architectural unit. Only the surveyed wall fallback
        // may reach below the actual roof edge at screen row 136.
        fun paint(g:Gatehouse,space:Int,tick:Long=0,animate:Boolean=true,
                  wet:Boolean=false,distance:Double=0.0):Int {
            b.clear()
            val eye=g.center+.5-distance
            GatehousePaint.draw(b,listOf(g),eye,g.floor-3.5,160f,128f,16f,tick,animate,
                space,eye,.7f,wet)
            check(b.dropped==0 && b.criticalDrops==0 && b.count<=space && b.canFitScene(128))
            val f=b.floats
            for(i in 0 until b.count) {
                val j=i*16
                check(f[j]<f[j+2] && f[j+1]<f[j+3] && f[j+11]>=.01f && f[j+15]>=.01f)
                if(g.hearthward && distance==0.0) {
                    check(f[j]>=128 && f[j+2]<=192 && f[j+1]>=72 && f[j+3]<=136)
                }
            }
            return b.floats.copyOf(16*b.count).contentHashCode()
        }
        val profiles=HashSet<List<Int>>()
        for(kind in 0..2)for(hand in listOf(-1,1)){
            val keeper=read(kind,hand,3,true)
            val vacant=read(kind,hand,2,true)
            val ordinary=read(kind,hand,3,false)
            check(keeper.hearthward && !ordinary.hearthward)
            val old=paint(ordinary,88)
            check(b.count==30 && old==paint(ordinary,34))
            val near=paint(keeper,88)
            check(near!=old && b.count in 70..77)
            check(near!=paint(keeper,88,31) && near!=paint(keeper,88,0,wet=true))
            check(near==paint(keeper,88,31,animate=false))
            check(paint(keeper,88,7,false,true)==paint(keeper,88,91,false,true))
            check(near!=paint(vacant,88))
            for(space in listOf(11,12,33,34,87,88)) {
                paint(vacant,space,distance=7.0)
                check(b.count==when{
                    space<12->0
                    space<34->12
                    space<88->34
                    kind==0->87
                    else->86
                })
            }
            paint(vacant,88,distance=24.0)
            check(b.count==0) // HomesteadPaint owns the offscreen crossbar.
            paint(keeper,12)
            check(b.count==10)
            // Compare the occupied tower rows without the standard, tint,
            // service lantern or weather. Each basic guild outline must read.
            if(hand==1)check(profiles.add(List(46){z->
                (0..5).sumOf{j->
                    val off=j*16
                    val y=135.5f-z
                    if(y in b.floats[off+1]..b.floats[off+3]) (b.floats[off+2]-b.floats[off]).toInt() else 0
                }
            }))
        }
        val district= listOf(read(0,-1,3,true),Gatehouse(111,-2,-1,1,2,511,0,2),
            Gatehouse(131,-2,-1,2,2,511,0,2))
        for(room in 0..156){
            val batch=LumenQuadBatch(room+128+64,64)
            GatehousePaint.draw(batch,district,108.5,-2.0,500f,140f,16f,87,true,room,108.5)
            check(batch.count<=room && batch.canFitScene(128) && batch.dropped==0)
            if(room>=36)check(batch.count>=30)
        }
    }
}
