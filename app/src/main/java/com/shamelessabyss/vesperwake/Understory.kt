// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** The UND1 shelf is always painted from the shaft towards the wall.
 * Every cut stays in two surveyed columns. Even the halo stops short of
 * the paid Lumen and the landing tile, whichever side the garden grew on. */
internal class Understory private constructor(
    val x:Int,val floor:Int,val dir:Int,val depth:Int,val stage:Int,val phase:Int,val variant:Int,
    val sibling:Understory?=null
) {
    val lit get()=stage==1 || stage==2

    companion object {
        const val LIMIT=110
        private const val INK=0xff211836.toInt()
        private const val NIGHT=0xff382550.toInt()
        private const val IRIS=0xff7c5092.toInt()
        private const val ROSE=0xffc572ab.toInt()
        private const val PEARL=0xfffff3d5.toInt()
        private const val GOLD=0xffffb851.toInt()
        private const val HONEY=0xffe46d39.toInt()
        private const val DEW=0xffa2fbeb.toInt()
        private const val BLUE=0xff508eb5.toInt()
        private const val SEA=0xff256986.toInt()

        fun read(p:IntArray):Understory? {
            if(p.size!=28 || p[15]!=0x554e4431)return null
            val x=p[16]
            val floor=p[17]
            val dir=p[18]
            val depth=p[19]
            if(x !in -65536..65535 || dir!=1 && dir!= -1 || x+dir*2 !in -65536..65535 ||
                depth !in 3..5 || floor !in -4096..4095 || floor-depth-1< -4096 ||
                p[20] !in 0..3 || p[21] !in 0..239 || p[22] !in 0..3)return null
            if(p[26]!=0 || p[27]!=0)return null
            val other=when(p[23]) {
                0 -> if(p[24]==0 && p[25]==0)null else return null
                0x44495031 -> {
                    if(x-dir*2 !in -65536..65535 || p[24] !in 0..3 || p[25]!=(p[22] xor 2))return null
                    Understory(x,floor,-dir,depth,p[24],p[21],p[25])
                }
                else -> return null
            }
            return Understory(x,floor,dir,depth,p[20],p[21],p[22],other)
        }
    }

    // Keep the gameplay focus first under pressure. Each side has its
    // own bounds test, so crossing the screen edge cannot hide its mate.
    fun drawPair(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,animate:Boolean,
                 heroX:Double=Double.NaN,heroY:Double=Double.NaN):Boolean {
        val focused=draw(b,mx,my,cx,cy,u,animate)
        val second=sibling?.draw(b,mx,my,cx,cy,u,animate)==true
        if(heroX.isFinite() && heroY.isFinite()) {
            // The second wall does not carry a backlink. Both hosts should
            // recognise a shared table whichever seam has mining priority.
            val table=stage==3 && sibling?.stage==3
            if(focused)Thimblewick.draw(b,this,mx,my,cx,cy,u,animate,heroX,heroY,table)
            if(second)Thimblewick.draw(b,sibling,mx,my,cx,cy,u,animate,heroX,heroY,table)
        }
        return focused
    }

    fun draw(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,animate:Boolean):Boolean {
        if(!b.artReady || !b.canFitScene(LIMIT) || u !in 1f..2048f ||
            !mx.isFinite() || !my.isFinite() || mx<=0 || my<=0)return false
        val ox=mx+(x+(if(dir>0)1 else 0)-cx).toFloat()*u
        val oy=my+(floor-cy).toFloat()*u
        val end=ox+dir*2*u
        if(!(maxOf(ox,end)>0 && minOf(ox,end)<2*mx && oy>0 && oy-depth*u<2*my))return false
        val q=u/32
        if(ox+q==ox || oy+q==oy)return false

        // Height above the dry floor in local pixels. Define both edges
        // in this coordinate system to avoid seams at non-integral zoom.
        fun cut(l:Int,z:Int,w:Int,h:Int,a:Int,d:Int=a) {
            val x0=ox+dir*l*q
            val x1=ox+dir*(l+w)*q
            b.gradient(minOf(x0,x1),oy-(z+h)*q,maxOf(x0,x1),oy-z*q,a,d)
        }

        val t=if(animate)phase else 36
        // Three-high shafts share their ceiling with a hanging colony.
        // A bracket grows out of the outer wall here. Its narrow root
        // curves back towards the seam, leaving the lamp socket clear.
        // Geometry depends solely on the bed, never on which way we look.
        if(depth==3) {
            val bloom=stage==3
            val bud=stage==2
            val rim=62+variant*2
            val dark=when(stage){1->0xff682961.toInt();2->0xff632845.toInt();3->0xff14485b.toInt();else->NIGHT}
            val gill=when(stage){1->ROSE;2->HONEY;3->0xff269888.toInt();else->SEA}
            val mid=when(stage){1->0xfffc93aa.toInt();2->GOLD;3->0xff9cdb8b.toInt();else->BLUE}
            val tip=if(lit)PEARL else DEW
            val vein=if(lit)GOLD else if(bloom)DEW else BLUE
            val tint=when(stage){1->0x77e86c9d;2->0x68ff8835;3->0x6028be9e;else->0x4c388ccf}
            cut(33,34,31,rim-34,tint,0x00152137)
            cut(34,rim,30,94-rim,0x00152137,tint)
            cut(8,0,22,23,0x00152137,tint)
            // Calcified runners and a thin luminous core.
            cut(9,0,21,4,gill,INK)
            cut(14,3,13,6,mid,dark)
            for(i in 0..4) {
                val a=19+i*2
                val z=5+i*6
                cut(a-4,z,8,8,gill,INK)
                cut(a-2,z,3,8,tip,vein)
            }
            for(i in 0..3) {
                val a=if(i==0)24 else 28+i*4
                val z=32+i*(i+1)/2
                cut(a,z,10,8,gill,dark)
                cut(a+2,z+3,7,3,tip,vein)
            }
            cut(44,39,9,rim-39,gill,dark)
            cut(45,40,3,rim-40,tip,vein)
            // Lobed fronds alternate along the climbing vine.
            for(i in 0..1) {
                val a=if(i==0)7 else 35
                val z=if(i==0)14+variant else 45
                cut(a+4,z,11,4,gill,dark)
                cut(a,z+4,12,5,mid,gill)
                cut(a+1,z+9,7,3,tip,mid)
                cut(a,z+10,3,4,tip)
                cut(a+7,z+5,5,2,tip)
            }
            if(bloom || bud) {
                cut(19,13,11,4,mid,gill)
                cut(24,17,7,5,DEW,gill)
                cut(27,22,4,3,PEARL,mid)
            }
            cut(42,rim-14,14,7,gill,dark)
            cut(44,rim-12,10,3,tip,mid)
            cut(14,0,10,2,tip,vein)
            // A warm folded spike or an open, ribbed fan.
            if(bud) {
                cut(40,rim-8,18,24,gill,dark)
                cut(43,rim+16,12,6,mid,gill)
                cut(46,rim+22,6,4,PEARL,GOLD)
                for(i in -1..1) {
                    val a=47+i*6
                    val z=rim-kotlin.math.abs(i)*7
                    cut(a-1,z,6,12,mid,gill)
                    cut(a,z+9,4,6,tip,mid)
                    cut(a,z,2,8,PEARL,mid)
                }
                cut(37,rim-7,6,9,DEW,SEA)
                cut(55,rim-7,6,9,DEW,SEA)
            } else {
                cut(36,rim-5,26,6,gill,INK)
                cut(40,rim-9,18,6,dark,INK)
                for(i in -3..3) {
                    val h=10-kotlin.math.abs(i)*2
                    cut(48+4*i,rim-h,2,h,tip,if(bloom)GOLD else gill)
                }
                cut(34,rim-1,30,3,mid,tip)
                cut(35,rim+2,28,5,gill,dark)
                cut(37,rim+7,24,5,mid,gill)
                cut(40,rim+12,18,4,tip,mid)
                cut(44,rim+16,10,2,PEARL,tip)
                for(i in 0..4)cut(38+i*5,rim+4+(i*3+variant)%5,2,2,if(i==t/48)PEARL else tip)
                if(bloom)for(i in 0..2) {
                    val z=rim+16+(if(i==1)4 else 0)
                    cut(38+i*8,z-4,6,7,DEW,gill)
                    cut(39+i*8,z+3,4,3,PEARL,mid)
                }
            }
            // A second flush on the bark and glints suspended beneath it.
            cut(47,43,17,4,gill,dark)
            cut(49,47,15,2,tip)
            cut(53,49,11,4,mid,gill)
            cut(55,53,7,2,tip)
            if(lit) {
                cut(41,33,12,2,PEARL,GOLD)
                cut(46,34,3,7,GOLD,PEARL)
                val glow=kotlin.math.abs(t%60-30)/8
                cut(14-glow,1,12+glow*2,3,GOLD,HONEY)
                cut(17,0,6,6,PEARL,GOLD)
            } else for(i in 0..1) {
                val h=8+4*i+variant
                val a=39+i*14
                cut(a,0,3,h,gill,dark)
                cut(a-3,h,9,2,tip)
                cut(a-1,h+2,5,3,mid,gill)
            }
            for(i in 0..6) {
                val beat=(t+37*i+13*variant)%120
                val x=35+(i*11+beat/9)%26
                val y=36+beat*55/120
                cut(x,y,2,2,if(beat in 40..73)PEARL else if(i%2==0)vein else GOLD)
            }
            return true
        }
        val ceiling=depth*32
        val rim=ceiling*2/3+2*variant-3
        val c=29+2*variant
        if(stage>=2) {
            // The root binds the earth with the lamp still present. Only
            // the confirmed moss bed can unfurl the two outer leaves.
            val bloom=stage==3
            val jade=0xff269888.toInt()
            val pine=0xff14485b.toInt()
            val lime=0xffc0f69c.toInt()
            val plum=0xff632845.toInt()
            val ember=0xffbc4935.toInt()
            val butter=0xffffdd70.toInt()
            val shell=if(bloom)DEW else butter
            val tint=if(bloom)0x653de4ab else 0x62f4885b
            val z=rim-(if(bloom)3 else 9)
            val pulse=kotlin.math.abs(t%60-30)
            cut(1,33,62,z-33,tint,0x0017364a)
            cut(4,z,56,ceiling-z,0x0017364a,tint)
            cut(5,0,26,34,0x00172c4e,tint)
            if(bloom)cut(32,0,31,33,0x00172c4e,0x403ddd9a)
            for(i in 0..1) {
                val x=if(i==0)6+variant else 56-variant
                val y=ceiling-12-(variant*7+i*11)%12
                cut(x,y,2,ceiling-y,INK,jade)
                cut(x-2,ceiling-4,6,4,pine,SEA)
                cut(x-1,y-3,4,4,jade,shell)
            }

            // Plaited stipe and a gold vein running all the way down
            // to the planted tile. The elbow clears the lamp by a pixel.
            val joint=maxOf(39,z/2+8)
            cut(9,0,21,4,jade,pine)
            cut(14,2,13,8,lime,pine)
            cut(16,5,9,joint-6,jade,pine)
            cut(18,5,4,joint-7,PEARL,jade)
            cut(19,joint-6,c-18,9,jade,pine)
            cut(c-7,joint,11,z-joint,DEW,pine)
            cut(c-6,joint,3,z-joint,PEARL,jade)
            cut(c-12,z-12,22,9,jade,pine)
            cut(c-8,z-15,14,5,lime,jade)
            cut(c-2,joint-1,2,z-joint-10,GOLD,HONEY)
            cut(22,joint-2,c-22,3,butter,HONEY)
            cut(22,11,2,joint-13,GOLD,HONEY)
            cut(16,9,8,3,butter,HONEY)
            cut(15,0,3,10,GOLD,PEARL)
            cut(12,0,9,2,PEARL)
            // Paired fronds. The first opens toward the shaft, the
            // second wraps the far side of the lamp like a curled wick.
            for(i in 0..1) {
                val x=if(i==0)2 else 21
                val y=if(i==0)17+variant else 40
                val w=if(i==0)17 else 25
                cut(x+3,y-7,w-6,6,jade,pine)
                cut(x,y-2,w,5,DEW,jade)
                cut(x+1,y+3,w-6,4,jade,pine)
                cut(x+4,y+7,w-12,3,lime,jade)
                cut(x,y+2,w-7,2,shell)
                cut(x+3,y+4,4,2,PEARL)
            }

            // Hanging seed bells. Their filaments grow out of the
            // underside and carry a moving pinprick of reflected light.
            // Only the far bell can descend into a vacated light well.
            for(d in -1..1 step 2) {
                val x=if(d<0)8+variant else c+(if(bloom)19 else 15)
                val y=if(d<0)z-24-variant else if(bloom)z-43+variant else maxOf(35,z-19-variant)
                val hook=!bloom && d<0
                val top=if(hook)z-4 else z+2
                cut(x-1,y+6,3,top-y-6,HONEY,plum)
                cut(x,y+6,1,top-y-7,butter,GOLD)
                if(hook) {
                    cut(x-1,z-5,c-x-10,3,ember,plum)
                    cut(x,z-3,c-x-11,1,GOLD)
                    cut(x+4,z-3,6,6,GOLD,ember)
                }
                cut(x-3,y+6,7,4,ember,plum)
                cut(x-5,y+3,11,5,GOLD,ember)
                cut(x-7,y,15,4,butter,HONEY)
                cut(x-6,y,12,1,PEARL)
                cut(x-2,y+4,3,4,PEARL,GOLD)
                cut(x-2,y-2,4,3,if((pulse<15)==(d<0))PEARL else GOLD)
            }
            if(bloom) {
                // An unfurled mint fan with a fluted amber underside.
                cut(c-25,z-5,50,9,plum,INK)
                cut(c-18,z-8,36,6,ember,plum)
                cut(c-12,z-10,24,4,HONEY,plum)
                for(d in -1..1 step 2)for(i in 0..4) {
                    val x=c+d*(3+5*i)
                    val y=z-10+i*2
                    cut(x-2,y,3,z-y,PEARL,if(i%2==0)GOLD else HONEY)
                }
                cut(c-28,z-2,56,4,PEARL,GOLD)
                cut(c-26,z+2,52,5,SEA,pine)
                cut(c-22,z+7,44,5,jade,pine)
                cut(c-16,z+12,32,4,lime,jade)
                cut(c-10,z+16,20,4,DEW,jade)
                cut(c-6,z+20,12,2,PEARL,DEW)
                for(d in -1..1 step 2) {
                    cut(c+d*23-4,z+4,8,6,DEW,jade)
                    cut(c+d*26-2,z+10,4,4,PEARL,DEW)
                    cut(c+d*15-4,z+5,8,4,lime,jade)
                    cut(c+d*11-3,z+9,6,5,DEW,jade)
                    cut(c+d*7-1,z+14,3,3,PEARL)
                }
                cut(c-4,z+4,9,6,lime,jade)
                cut(c-2,z+9,5,5,PEARL,lime)
                cut(c-1,z+15,2,4,PEARL)
                for(i in 0..1) {
                    val x=3+i*22
                    val y=5+i*4
                    cut(x+2,0,2,y,jade,pine)
                    cut(x,y-2,6,4,lime,jade)
                    cut(x+1,y+2,4,2,PEARL,lime)
                }
                cut(38,1,24,12,0x00266765,0x4a34d0a0)
                cut(43+variant,2,12,1,jade)
                cut(47+variant,3,4,1,DEW)
            } else {
                // Still folded. Three lit petals overlap a deep
                // garnet throat, leaving a bright seam on the bud.
                cut(c-16,z-5,32,8,ember,plum)
                cut(c-19,z,38,12,HONEY,plum)
                cut(c-15,z+12,30,8,HONEY,ember)
                cut(c-11,z+20,22,6,GOLD,HONEY)
                cut(c-6,z+26,12,4,butter,HONEY)
                cut(c-3,z+30,6,3,PEARL,GOLD)
                for(d in -1..1 step 2) {
                    cut(c+12*d-6,z,12,7,GOLD,ember)
                    cut(c+14*d-4,z+6,8,7,butter,HONEY)
                    cut(c+12*d-2,z+13,4,5,PEARL,GOLD)
                    cut(c+9*d-1,z+18,3,4,PEARL,GOLD)
                    cut(c+14*d-4,z-4,8,5,jade,pine)
                    cut(c+17*d-3,z,6,6,lime,jade)
                    cut(c+19*d-2,z+5,4,5,DEW,jade)
                }
                cut(c-7,z-5,14,9,ember,plum)
                cut(c-7,z+4,14,9,GOLD,ember)
                cut(c-5,z+13,10,8,butter,HONEY)
                cut(c-3,z+21,6,5,PEARL,butter)
                cut(c-2,z+6,4,9,PEARL,GOLD)
                cut(c-1,z,2,5,butter,HONEY)
            }
            for(i in 0..9) {
                val beat=(t+i*43+variant*19)%120
                val x=(if(i%2==0)4 else 37)+(i*17+variant*7)%20+
                    kotlin.math.abs(beat%40-20)/5
                val low=if(i%2==0 || bloom)6 else 35
                val y=low+(ceiling-low-5)*beat/120
                val flare=beat in 54..65
                cut(x-1,y,if(flare)5 else 2,2,if(flare)PEARL else if(i%3==0)DEW else GOLD)
                if(flare)cut(x+1,y-1,1,5,PEARL)
            }
            return true
        }
        val gleam=if(lit)PEARL else DEW
        val edge=if(lit)GOLD else BLUE
        val glow=if(lit)0x67ff9376 else 0x3841a2c4
        val heart=if(lit)0xfffb93aa.toInt() else 0xff8ac6ca.toInt()
        val vein=if(lit)ROSE else SEA
        val shade=if(lit)IRIS else NIGHT
        val crown=if(lit)0xff87468f.toInt() else 0xff425a8a.toInt()
        val swell=kotlin.math.abs(t%80-40)

        // Backlight and pearl strands tucked into the stone overhead.
        cut(1,33,62,rim-33,glow,0x00172a50)
        cut(4,rim,56,ceiling-rim,0x0009203b,glow)
        cut(6,0,26,33,0x00316695,glow)
        for(i in 0..2) {
            val x=if(i==2)57 else 4+i*10+variant
            val y=ceiling-11-(i*9+variant*4)%16
            cut(x,y,2,ceiling-y,INK,SEA)
            cut(x-1,ceiling-4,5,4,NIGHT,BLUE)
            cut(x-1,y-3,4,5,SEA,DEW)
            cut(x,y-3,2,2,if(swell/14==i)PEARL else BLUE)
        }

        // A crooked stipe bends from the mineral seam to a vaulted fan.
        val elbow=rim/2
        cut(9,0,21,5,SEA,INK)
        cut(13,3,14,6,BLUE,NIGHT)
        cut(16,6,11,elbow-5,shade,INK)
        cut(18,6,4,elbow-5,heart,SEA)
        cut(21,elbow-5,10,10,heart,NIGHT)
        cut(c-9,elbow+3,13,rim-elbow-7,IRIS,NIGHT)
        cut(c-8,elbow+4,5,rim-elbow-8,DEW,SEA)
        cut(c-3,elbow+7,3,rim-elbow-14,heart,shade)
        cut(c-12,rim-16,21,6,IRIS,INK)
        cut(c-11,rim-14,18,4,heart,shade)

        // Bell profile, lit underside and split gills. The rim stays wide
        // enough to read as a single parasol in the compact camera.
        cut(c-26,rim-6,52,9,INK,NIGHT)
        cut(c-21,rim-10,42,6,shade,INK)
        cut(c-13,rim-12,26,5,vein,INK)
        for(d in -1..1 step 2)for(i in 0..4) {
            val x=c+d*(3+5*i)
            val y=rim-11+i*2
            cut(x-2,y,3,rim-y,gleam,vein)
        }
        cut(c-28,rim-2,56,4,heart,gleam)
        cut(c-26,rim+2,52,4,shade,crown)
        cut(c-23,rim+6,46,4,crown,shade)
        cut(c-20,rim+10,39,4,vein,crown)
        cut(c-16,rim+14,31,4,heart,vein)
        cut(c-11,rim+18,21,3,gleam,heart)
        cut(c-5,rim+21,12,1,gleam)
        cut(c-20,rim+8,9,3,heart,vein)
        cut(c-16,rim+11,7,3,gleam,heart)
        cut(c+11,rim+6,9,5,shade,crown)
        for(i in 0..5) {
            val x=c-22+i*8
            val y=rim+4+(i*7+variant*5)%8
            cut(x,y,3,2,if(i==swell/7)PEARL else heart)
        }

        // Shelves grow from the far wall, never down into a placed lamp.
        fun shelf(x:Int,z:Int,w:Int) {
            // A narrow bracket joins each little crown to the stem.
            if(x<32)cut(10,z-7,18,5,vein,NIGHT)
            else cut(23,z-7,x-14,5,vein,NIGHT)
            cut(x,z-4,w,5,shade,INK)
            cut(x+2,z-7,w-4,4,vein,NIGHT)
            cut(x,z,w,2,gleam)
            cut(x+1,z+2,w-2,3,crown,shade)
            cut(x+4,z+5,w-6,3,heart,vein)
            cut(x+6,z+8,w-10,2,gleam)
        }
        shelf(43-variant,41,21+variant)
        shelf(3,elbow+4,17)
        if(depth>3)shelf(43,elbow+18,19)

        // Two delicate fruiting bodies at the near foot of the stalk.
        for(i in 0..1) {
            val x=5+i*7
            val z=10+i*(8+variant)
            cut(x-1,0,3,z,heart,SEA)
            cut(x-4,z-2,9,3,IRIS,INK)
            cut(x-5,z,11,2,gleam)
            cut(x-4,z+2,9,3,vein,crown)
            cut(x-2,z+5,5,2,heart)
        }
        if(lit) {
            // Follow the vein back from the lamp, down to the seam.
            cut(30,34,20,2,HONEY,GOLD)
            cut(46,33,5,4,GOLD,PEARL)
            cut(28,24,3,12,PEARL,GOLD)
            cut(23,22,7,3,GOLD,HONEY)
            cut(22,13,2,10,PEARL,GOLD)
            cut(17,11,7,3,GOLD,HONEY)
            cut(16,2,2,11,PEARL,GOLD)
            cut(9,0,15,2,GOLD,HONEY)
            cut(13,1,7,2,PEARL)
            val pulse=t%60/10
            for(i in 0..5) {
                val x=when(i){0->39;1->29;2->26;3->22;4->19;else->16}
                val z=when(i){0->34;1->29;2->23;3->17;4->12;else->6}
                val r=if(pulse==i)2 else 1
                cut(x-r,z-r,2*r+1,2*r+1,if(pulse==i)PEARL else GOLD)
            }
        } else {
            // Empty socket. A few warm flakes cling to the shelf and
            // pale shoots cradle the unoccupied stone between them.
            for(i in 0..1) {
                val x=35+22*i
                cut(x,0,4,7,BLUE,SEA)
                cut(x,7,4,2,edge)
                cut(x+1,9,2,3,DEW,BLUE)
                cut(x+1,22+swell/10,2,2,GOLD)
            }
            cut(43,0,10,1,GOLD)
            cut(47,1,2,2,PEARL)
        }
        // Each spore drifts within one column. The two far streams
        // begin above the socket, and none crosses the stone roof.
        for(i in 0 until if(lit)10 else 5) {
            val far=i%2==1
            val period=if(lit)120 else 240
            val beat=(t+i*43+variant*19)%period
            val x=(if(far)36 else 3)+(i*17+variant*7)%21+kotlin.math.abs(beat%40-20)/5
            val foot=if(far)35 else 6
            val z=foot+(ceiling-foot-4)*beat/period
            val size=if(beat in period/3..period*2/3)3 else 2
            cut(x,z,size,size,if(size==3)gleam else if(lit)DEW else BLUE)
        }
        return true
    }
}
