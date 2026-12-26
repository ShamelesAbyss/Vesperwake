// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.*

internal object SmartGroveChecks {
    fun verify() {
        fun road(session:Long=7,page:Int=1,hunt:Boolean=false,edit:(IntArray)->Unit={}):WaterRoad {
            val p=IntArray(28)
            p[0]=RootsPanel.QUERY
            p[1]=770
            p[3]=124
            p[7]=3
            p[9]=1
            p[15]=-1
            p[16]=8
            p[17]=2
            p[18]=9
            p[19]=4
            p[20]=4
            p[22]=420
            p[24]=20
            edit(p)
            val panel=RootsPanel(page,p,IntArray(0),IntArray(0))
            val wild=IntArray(28).apply { this[14]=if(hunt)2 else 0 }
            return WaterRoad(IntArray(28).apply { this[27]=0x54524c31 },session,wild,panel)
        }
        val direct=MobileIntent(aimActive=true,point=WorldPoint(-.5,6.5),smart=false)
        val stick=direct.copy(aimX=1.0,point=WorldPoint(2.9,7.28),smart=true)
        val open=road()
        fun pick(input:MobileIntent=direct,live:WaterRoad=open,tool:Tile=Tile.AIR,armed:Boolean=false,
                 smart:Boolean=true,x:Double=-1.5,wall:(Int,Int)->Boolean={_,_->false})=
            SmartGrove.pick(live,input,x,7.28,smart,tool,armed){ col,row ->
                if(row>=8 || wall(col,row))Tile.STONE else Tile.AIR
            }
        val stem=checkNotNull(pick())
        check(stem.column==-1 && stem.row==7 && stem.road.roots!!.verb(stem.side)==124)
        check(pick(stick)!=null && pick(stick.copy(point=WorldPoint(-5.9,7.28)))==null)
        check(pick(stick.copy(point=WorldPoint(.4,10.5)))==null)
        check(pick(direct.copy(point=WorldPoint(0.0,6.5)))==null)
        check(pick(direct.copy(point=WorldPoint(-.1,8.0)))==null)
        check(pick(direct.copy(point=WorldPoint(-.5,3.9)))==null)
        check(pick(direct.copy(point=WorldPoint(-.5,3.9)),road { it[17]=3 })!=null)
        check(pick(x=-.5)!=null && pick(stick,x=-.5)==null)
        check(pick(x=-2.5){ col,row -> col==-2 && row==7 }==null)
        check(pick { col,row -> col==-1 && row==6 }==null)
        check(pick { col,row -> col==-1 && row==7 }==null)
        check(pick(direct.copy(locked=true))==null && pick(direct.copy(aimActive=false))==null)
        check(pick(armed=true)==null && pick(smart=false)==null)
        for(tool in Tile.entries.filter { it!=Tile.AIR })check(pick(tool=tool)==null)
        for(page in 0..8)if(page!=1)check(pick(live=road(page=page))==null)
        for(stage in listOf(0,1,4,5,6,7))check(pick(live=road { it[17]=stage })==null)
        for(verb in listOf(0,120,121,122,123,125,126,127,128,129,130,131))
            check(pick(live=road { it[3]=verb })==null)
        for(index in listOf(0,7,9,18,19,20,24))check(pick(live=road { it[index]=0 })==null)
        check(pick(live=road(hunt=true))==null && pick(live=road(session=0))==null)
        val logs=road { it[3]=127;it[4]=125;it[17]=5;it[19]=0;it[24]=0;it[27]=10 }
        val pile=checkNotNull(pick(stick,logs))
        check(pile.logs && pile.side==7 && pick(direct,logs)==null)
        val reissued=checkNotNull(pick(live=road { it[1]++;it[19]-- }))
        val changed=checkNotNull(pick(live=road { it[22]++ }))
        val grip=GroveGrip()
        fun hold(tick:Long,current:SmartGrove?=stem,auto:Boolean=true)=grip.poll(true,false,null,current,tick,auto)
        fun release(){ check(grip.poll(false,false,null,null,0,false)==null && !grip.blocks) }
        check(hold(0)==stem && grip.blocks)
        check(hold(1,reissued)==null && hold(4,reissued)==reissued)
        check(hold(8,changed)==null && hold(12)==null && grip.blocks)
        release()
        check(hold(16)==stem && hold(20,null)==null && hold(40,pile)==null && grip.blocks)
        release()
        check(hold(44,pile)==pile && hold(48,pile)==null)
        release()
        check(hold(52,auto=false)==stem && hold(80)==null)
        release()
        check(hold(84,null)==null && hold(88)==null && !grip.blocks)
        release()
        check(grip.poll(true,true,stem,reissued,90,true)==null && grip.blocks)
        check(grip.poll(true,true,stem,stem,91,false)==stem)
        check(grip.poll(true,true,stem,pick(live=road(session=9)),92,true)==null && grip.blocks)
        release()
        var layouts=0
        for((w,h) in listOf(320 to 240,720 to 1600,1600 to 720,1482 to 1350,1768 to 2208,2560 to 1600))
            for(u in listOf(12f,24f,42f)) {
                val mx=w/2f
                val my=h/2f
                val point=WorldPoint.project(mx+u,my-.78f*u,mx,my,-1.5,7.28,u)
                check(stem.sameStem(checkNotNull(pick(direct.copy(point=point)))))
                val b=LumenQuadBatch(14,4)
                stem.draw(b,-1.5,7.28,mx,my,u)
                pile.draw(b,-1.5,7.28,mx,my,u)
                check(b.count==10 && b.dropped==0 && b.floats.all { it.isFinite() })
                stem.draw(b,-1.5,7.28,mx,my,u)
                check(b.attempted==10)
                layouts++
            }
        println("SMART_GROVE_PASS $layouts layouts and zooms, clear sight, manual and tool safety, hold ownership, stale offers, HUD reserve")
    }
}
