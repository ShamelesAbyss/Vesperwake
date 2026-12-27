// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Decorative fittings behind the real walkable room. One admission per
 * facade. Player, actors, tiled walls and collision keep their own passes. */
internal object GatehousePaint {
    const val SIMPLE=12
    const val DETAIL=34
    const val KEEP=128
    private const val SHADOW=0xff201c35.toInt()
    private const val OAK=0xff623647.toInt()
    private const val MORTAR=0xff99768b.toInt()
    private const val BRASS=0xffffb96d.toInt()
    private const val SHELL=0xffffedba.toInt()
    private const val JADE=0xff97ffdc.toInt()
    private const val TEAL=0xff308486.toInt()
    private const val PEACH=0xffe66b56.toInt()

    fun window(rooms:List<Gatehouse>,col:Int,row:Int):Boolean {
        for(i in rooms.indices){
            val r=rooms[i]
            if(r.stage==2 && r.center==col && r.floor-1==row)return false
        }
        return true
    }

    fun draw(b:LumenQuadBatch,rooms:List<Gatehouse>,cx:Double,cy:Double,
             mx:Float,my:Float,u:Float,tick:Long,animate:Boolean,allowance:Int=3*DETAIL,
             player:Double?=null,day:Float=0f,rain:Boolean=false,home:Int?=null) {
        if(rooms.isEmpty() || !u.isFinite() || u<1f || u>4096f || !cx.isFinite() || !cy.isFinite() ||
            mx<=0f || my<=0f || !mx.isFinite() || !my.isFinite())return
        // Even with a full regional strip (224), player home (144) and
        // all nine destinations (396) we have 36 of 800 left for three signs.
        val start=b.count
        for(i in rooms.indices) {
            val room=rooms[i]
            if(room.faults and 8!=0)continue
            val ox=mx+(room.center+.5-cx).toFloat()*u
            val ground=my+(room.floor-cy).toFloat()*u
            val left=allowance-(b.count-start)
            if(left<SIMPLE || !b.canFitScene(KEEP+SIMPLE))return
            if(ox+2*u<=0f || ox-2*u>=mx*2)continue
            if(ground<=0 || ground-5*u>=my*2)continue
            val reserve=(rooms.lastIndex-i)*SIMPLE
            val fine=u>=10 && left>=DETAIL+reserve && b.canFitScene(KEEP+DETAIL+reserve)
            val unit=u/16f
            // The sunward sign projects away from the torch of the main arch.
            fun panel(x:Int,z:Int,w:Int,h:Int,top:Int,bottom:Int=top) {
                val l=if(room.hand<0)-x-w else x
                b.gradient(ox+l*unit,ground-(z+h)*unit,ox+(l+w)*unit,ground-z*unit,top,bottom)
            }
            val complete=room.service>=2
            val live=room.service==3
            val high=when(room.kind){0->BRASS;1->JADE;else->SHELL}
            val mid=when(room.kind){0->MORTAR;1->TEAL;else->PEACH}
            val phase=if(animate)((tick/14+room.watch) and 7L).toInt() else 0
            // The post stays inside the dry apron. Its lantern hangs above
            // the highest legal roof tile even during a partial repair.
            if(!complete) {
                if(room.faults and 1!=0)continue
                panel(18,0,3,62,OAK,SHADOW)
                panel(10,59,13,3,mid,SHADOW)
                panel(9,49,9,10,SHADOW)
                panel(10,50,7,8,mid,OAK)
                panel(12,51,3,6,if(room.stage==2)JADE else high)
                if(fine) {
                    panel(18,3,1,56,mid,OAK)
                    panel(17,0,6,3,MORTAR,SHADOW)
                    panel(17,46,5,2,BRASS,OAK)
                    panel(12,59,8,1,BRASS)
                    panel(18,62,3,2,BRASS)
                    panel(12,50,3,1,OAK)
                    panel(19,36,4,8,mid,OAK)
                }
                continue
            }
            // The detailed survey only spans player column −8…+7. Keep
            // completed timber behind the real roof until all three bays
            // have entered that survey. No extra tile or inferred wall.
            val distant=room.service==2 && room.fitted==511 && room.faults==0 &&
                player!=null && kotlin.math.abs(room.center+.5-player)>5.5
            if(distant) {
                panel(-24,0,48,32,0xff864433.toInt(),0xff532e31.toInt())
                if(fine) {
                    for(h in 1..5)panel(-24,h*32/6,48,1,0xff391f2c.toInt())
                    for(j in 0..1)panel(-24+45*j,0,3,32,0xffb87849.toInt(),0xff87462d.toInt())
                }
                panel(-6,18,12,10,0xfffaac51.toInt(),0xffffdd89.toInt())
                if(fine) {
                    panel(-1,18,2,10,0xff563139.toInt())
                    panel(-6,23,12,1,0xff563139.toInt())
                }
            }
            panel(-24,48,49,3,high,OAK)
            panel(-20,51,42,4,mid,SHADOW)
            when(room.kind) {
                0 -> for(j in 0..2)panel(-20+16*j,55,9,6,MORTAR,SHADOW)
                1 -> {panel(-15,55,32,4,TEAL,SHADOW);panel(-10,59,20,4,JADE,TEAL);panel(-5,63,10,3,JADE)}
                else -> for(j in 0..2)panel(-17+j*11,55,11,6+4*j,PEACH,OAK)
            }
            panel(15,49,3,13,BRASS,OAK)
            panel(15,60,13,2,high)
            panel(23,55,1,5,OAK)
            panel(19,50,9,7,SHADOW)
            panel(20,51,7,5,if(live)SHELL else JADE,if(live)BRASS else TEAL)
            if(!fine)continue
            if(!distant) {
                for(j in 0..4)panel(-19+8*j,50,3,2,BRASS,OAK)
                panel(22,49,3,2,BRASS);panel(23,52,1,4,SHELL)
            }
            when(room.kind) {
                0 -> {
                    for(j in 0..2) {
                        panel(-20+16*j,60,9,2,BRASS,MORTAR)
                        panel(-17+16*j,55,3,4,SHADOW)
                    }
                    panel(-5,56,12,1,BRASS)
                }
                1 -> {
                    for(j in 0..4)panel(-13+6*j,54,3,5,TEAL,OAK)
                    panel(-18,58,38,1,JADE)
                    panel(-2,62,3,7,BRASS)
                }
                else -> {
                    for(j in 0..2) {
                        panel(-17+11*j,60+4*j,11,2,high,PEACH)
                        panel(-15+11*j,56,3,4+4*j,OAK,SHADOW)
                    }
                    panel(9,66,2,7,BRASS)
                }
            }
            // Narrow cloth streamers give the three guilds a common mark.
            val sway=when(phase){1,2,3->1;5,6,7->-1;else->0}
            panel(-2,55,2,14,SHADOW)
            panel(0,65,8,4,if(live)SHELL else high,mid)
            panel(8,67+sway,5,2,high)
            panel(8,65+sway,3,1,mid)
            panel(-3,69,4,2,BRASS)
            if(live)panel(17,48,14,12,0x29ffe482,0x04ffb14f)
        }
        // Onscreen rooms always have first call on the shared reserve.
        if(player==null)return
        for(i in rooms.indices) {
            if(allowance-(b.count-start)<SIMPLE)return
            val room=rooms[i]
            if(kotlin.math.abs(room.center+.5-cx)*u>=mx+2*u)
                WatchSignal.draw(b,room,cx,cy,player,mx,my,u,day,rain,if(animate)tick else 0L,home)
        }
    }
}
