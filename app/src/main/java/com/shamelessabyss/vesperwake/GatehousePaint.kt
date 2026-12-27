// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Decorative fittings behind the real walkable room. One admission per
 * facade. Player, actors, tiled walls and collision keep their own passes. */
internal object GatehousePaint {
    const val SIMPLE=12
    const val DETAIL=34
    const val HEARTH=88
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
            val keep=room.hearthward && room.stage==2 && room.fitted==511 && room.faults==0 &&
                room.service in 2..4 && room.kind in 0..2
            if(ground<=0 || ground-(if(keep)7 else 5)*u>=my*2)continue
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
            if(keep) {
                val rich=fine && left>=HEARTH+reserve &&
                    b.canFitScene(KEEP+HEARTH+reserve-(if(distant)11 else 0))
                crown(b,room,ox,ground,unit,if(animate)tick else 0L,day,rain,fine,rich)
                continue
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
            // The registered home already has its measured roof and gold
            // standard in HomesteadPaint. Don't light a second ridge.
            if(room.hearthward)continue
            if(kotlin.math.abs(room.center+.5-cx)*u>=mx+2*u)
                WatchSignal.draw(b,room,cx,cy,player,mx,my,u,day,rain,if(animate)tick else 0L,home)
        }
    }

    // The keep begins on the top edge of the three real stone roof tiles.
    // Its facade, home standard and keeper's service lamp fit ten strokes.
    // Leave eleven of the higher tiers for the distant timber infill.
    private fun crown(b:LumenQuadBatch,r:Gatehouse,x:Float,y:Float,p:Float,tick:Long,
                      day:Float,rain:Boolean,fine:Boolean,rich:Boolean) {
        fun cut(l:Int,z:Int,w:Int,h:Int,c:Int,low:Int=c) {
            val a=if(r.hand<0)-l-w else l
            b.gradient(x+a*p,y-(z+h)*p,x+(a+w)*p,y-z*p,c,low)
        }
        val sun=if(day.isFinite())day.coerceIn(0f,1f)*(if(rain).63f else 1f) else 0f
        fun tone(a:Long,z:Long)=0xff000000.toInt() or ClassicVista.tint(a,z,sun)
        val kind=r.kind
        val stone=tone(0x4b4265,0xb49787)
        val scarf=when(kind){0->tone(0x393b66,0x666283);1->tone(0x13425c,0x328b89);else->tone(0x672e55,0xbd5041)}
        val rim=when(kind){0->tone(0x917dac,0xe2bf99);1->tone(0x53acac,0x98ebc7);else->tone(0xd67562,0xffb267)}
        val time=if(tick==0L)0 else Math.floorMod((tick%384L).toInt()+13*r.watch,384)
        val sway=when(time/16 and 7){1,2,3->1;5,6,7->-1;else->0}
        val flare=when(time/6 and 3){1->2;3->-1;else->0}
        val fire=if(flare<0)BRASS else SHELL
        val wick=if(r.service==3)SHELL else JADE
        val staff:Int
        val crest:Int
        when(kind) {
            0 -> { // Two ashlar towers, unequal crowns and a covered bridge.
                staff=10;crest=90
                cut(-22,48,44,17,stone,SHADOW)
                cut(-19,65,13,15,stone,scarf)
                cut(4,65,15,21,stone,scarf)
                cut(-21,78,17,6,scarf,SHADOW)
                cut(2,84,19,6,scarf,SHADOW)
                cut(-7,64,12,6,scarf,SHADOW)
                if(fine) {
                    for(i in 0..1){
                        val l=if(i==0)-21 else 2
                        val z=if(i==0)84 else 90
                        cut(l,z-2,17+2*i,2,rim,stone)
                        cut(l,z,4,4,stone,scarf)
                        cut(l+13+2*i,z,4,4,stone,scarf)
                        cut(l+7+i,z-13,3,6,fire,PEACH)
                    }
                }
                if(rich) {
                    for(i in 0..1){
                        val l=if(i==0)-21 else 2
                        val z=if(i==0)84 else 90
                        cut(l+2,65,2,z-71,rim,stone)
                        cut(l+12+2*i,65,3,z-71,scarf,SHADOW)
                        cut(l+4,z-15,9+2*i,10,SHADOW)
                        cut(l+5,z-14,7+2*i,8,OAK,scarf)
                        cut(l+7+i,z-13,3,6,fire,PEACH)
                        cut(l+5,z-11,7+2*i,1,BRASS)
                        cut(l+5,z-16,7+2*i,2,rim,scarf)
                        cut(l+7,z,3+i,3,stone,scarf)
                        for(j in 0..2)cut(l+2+j*5,z-7,3,3,scarf,SHADOW)
                    }
                    cut(-19,62,38,3,scarf,SHADOW)
                    for(j in 0..3)cut(-17+9*j,63,6,1,rim)
                }
            }
            1 -> { // Salt-green tile courses over an open lantern gallery.
                staff=-2;crest=86
                cut(-20,48,40,15,OAK,SHADOW)
                cut(-25,62,50,5,scarf,SHADOW)
                cut(-13,67,24,9,TEAL,SHADOW)
                cut(-18,75,34,4,scarf,SHADOW)
                cut(-12,79,22,4,scarf,TEAL)
                cut(-7,83,12,3,rim,scarf)
                if(fine) {
                    cut(-26,66,52,2,rim,scarf)
                    cut(-19,78,36,2,rim,TEAL)
                    for(i in 0..1){
                        val l=if(i==0)-25 else 19
                        cut(l,68,6,3,BRASS,scarf)
                        cut(l+3,71,2,3,rim,scarf)
                        cut(-10+i*11,69,7,5,fire,BRASS)
                    }
                }
                if(rich) {
                    for(i in 0..1){
                        val l=if(i==0)-21 else 17
                        cut(l,68,3,7,OAK,SHADOW)
                        cut(l,75,3,3,BRASS,scarf)
                        cut(l+1,78,2,2,JADE)
                        cut(-18+i*32,68,2,7,BRASS,OAK)
                        cut(-8+i*11,69,2,5,TEAL,SHADOW)
                        cut(-10+i*11,71,7,1,BRASS)
                        cut(-20+i*36,74,2,4,rim,TEAL)
                        cut(-23+i*42,75,4,2,BRASS,scarf)
                    }
                    for(j in 0..4)cut(-18+8*j,63,4,3,TEAL,SHADOW)
                    for(j in 0..2)cut(-10+7*j,81,4,1,rim)
                    cut(-4,69,4,5,OAK,SHADOW)
                    cut(-3,70,2,3,JADE,TEAL)
                }
            }
            else -> { // The eyrie's copper wing climbs away from the arch.
                staff=13;crest=93
                cut(-20,48,40,15,stone,OAK)
                cut(-21,63,14,6,scarf,OAK)
                cut(-10,63,12,13,scarf,OAK)
                cut(1,63,17,21,stone,SHADOW)
                cut(-2,82,23,5,scarf,SHADOW)
                cut(6,87,12,6,scarf,OAK)
                if(fine) {
                    for(i in 0..2){
                        cut(-22+12*i,68+7*i,14,2,rim,PEACH)
                        cut(-19+12*i,63+7*i,3,5,BRASS,scarf)
                    }
                    cut(5,91,14,2,rim,scarf)
                    cut(10,71,4,9,fire,PEACH)
                }
                if(rich) {
                    for(i in 0..2){
                        val l=-22+12*i
                        val z=68+7*i
                        cut(l-1,z,5,2,SHELL,BRASS)
                        cut(l-2,z+2,4,2,BRASS,scarf)
                        cut(l+7,z-4,2,4,OAK,SHADOW)
                        cut(l+7,z-2,2,2,rim,PEACH)
                        cut(l+1,z-3,2,3,rim,OAK)
                    }
                    cut(8,67,8,15,OAK,SHADOW)
                    cut(10,70,4,10,fire,PEACH)
                    cut(11,68,1,12,OAK)
                    cut(9,75,6,1,OAK)
                    cut(7,67,10,2,rim,OAK)
                    cut(17,65,2,17,scarf,SHADOW)
                    cut(18,71,2,6,rim,scarf)
                    cut(15,84,7,3,rim,OAK)
                    cut(11,87,7,1,SHADOW)
                    cut(18,92,3,3,BRASS,scarf)
                    cut(20,95,2,2,SHELL,BRASS)
                }
            }
        }
        // Gold crossbar identifies the home. Keep guild colours separate
        // from the coral and turquoise bands used for Atlas destinations.
        cut(staff-1,crest,2,12,BRASS,OAK)
        cut(staff-5,crest+9,11,3,SHELL,BRASS)
        cut(18,50,10,9,SHADOW)
        cut(20,51,6,6,wick,if(r.service==3)BRASS else TEAL)
        if(!fine)return
        cut(-24,48,48,3,rim,SHADOW)
        cut(16,59,13,2,BRASS,OAK)
        val silk=when(kind){0->0xff8798ee.toInt();1->JADE;else->0xffff9654.toInt()}
        cut(staff+1,crest+3,10,6,silk,scarf)
        cut(staff+11,crest+7+sway,5,2,silk,rim)
        cut(staff+11,crest+3+sway,3,2,rim,scarf)
        if(!rich)return

        // A brazier in the sheltered middle bay. The two outer lancets
        // share its warmth, never the green service cue.
        for(i in 0..1){
            val l=-15+i*22
            cut(l,52,8,10,SHADOW)
            cut(l+1,54,6,6,BRASS,PEACH)
            cut(l+2,60,4,2,fire,BRASS)
            cut(l+3,53,2,8,OAK)
            cut(l,57,8,1,OAK)
            cut(l-1,51,10,2,stone,scarf)
        }
        cut(-6,51,12,11,SHADOW)
        cut(-5,52,10,9,0x39ff8557,0xbeee513c.toInt())
        cut(-4,52,8,3,OAK,SHADOW)
        cut(-3,55,6,4,PEACH,BRASS)
        cut(-1+sway,56,2,4+flare,BRASS,PEACH)
        cut(-1,55,2,3,fire)
        cut(-4,54,8,1,BRASS)
        cut(22,51,1,6,OAK)
        cut(19,57,8,1,rim,SHADOW)
        cut(17,49,12,11,if(r.service==3)0x2effd874 else 0x218ce8df,0x05948572)
        cut(staff-1,crest+12,2,2,SHELL,BRASS)
        cut(staff+4,crest+4,2,4,SHELL,BRASS)
        // Two trails tucked against the outer eave. Freeze both at rest.
        for(j in 0..1) {
            val age=(time/2+17*j) and 31
            if(rain) cut(28+j,58-age*age/96,1,3,0x8db8ffff.toInt(),0x387ea9ca)
            else cut(2*j-1+sway,59+age/8,1,1,if(j==0)BRASS else SHELL)
        }
    }
}
