// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** The UND1 shelf is always painted from the shaft towards the wall.
 * Every cut stays in two surveyed columns. Even the halo stops short of
 * the paid Lumen and the landing tile, whichever side the garden grew on. */
internal class Understory private constructor(
    val x:Int,val floor:Int,val dir:Int,val depth:Int,val lit:Boolean,val phase:Int,val variant:Int
) {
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
                p[20] !in 0..1 || p[21] !in 0..239 || p[22] !in 0..3)return null
            for(i in 23..27)if(p[i]!=0)return null
            return Understory(x,floor,dir,depth,p[20]==1,p[21],p[22])
        }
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
        val ceiling=depth*32
        val rim=ceiling*2/3+2*variant-3
        val c=29+2*variant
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
