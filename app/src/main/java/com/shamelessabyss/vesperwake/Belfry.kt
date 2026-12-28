// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** The open return path and launch window come from Rust. Two Pearl bats
 * repeat the directions in the air pockets that the survey has checked. */
internal class Belfry private constructor(val x:Int,val lip:Int,val floor:Int,
                                         val phase:Int,val ready:Boolean) {
    val hint:String get() {
        val start=if(ready)"The gold crests mark your lift." else "Center yourself under the gap at $x, $floor and release Jump."
        return "$start Jump straight up. Steer left or right once your feet clear the lip. Keep both lamps lit until you land."
    }

    fun draw(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,animate:Boolean):Boolean {
        if(!b.artReady || !b.canFitScene(LIMIT) || u !in 1f..2048f ||
            !mx.isFinite() || !my.isFinite() || mx<=0 || my<=0)return false
        val ox=mx+(x+.5-cx).toFloat()*u
        val oy=my+(lip-cy).toFloat()*u
        val depth=floor-lip
        if(!(ox> -2.5f*u && ox<2*mx+2.5f*u && oy> -depth*u && oy<2*my+u))return false

        val q=u/32
        if(ox+q==ox || oy+q==oy)return false
        val t=if(animate)phase else 20
        val pulse=1f-kotlin.math.abs(t%40-20)/20f
        val arc=kotlin.math.abs(t%80-40)/40f
        val base=depth*32f
        val call=if(ready)GOLD else MINT
        val wingSize=maxOf(1f,27*q)
        fun bead(dx:Float,dy:Float,w:Float,h:Float,ink:Int) {
            val l=ox+(dx-w*.5f)*q
            val top=oy+(dy-h*.5f)*q
            b.rect(l,top,l+w*q,top+h*q,ink)
        }
        // Shaft and two swept feathers. The lower pair draws inward.
        // Above the stone rim the same gesture opens onto either ledge.
        fun turn(tip:Float,y:Float,d:Int,ink:Int) {
            bead(tip-7*d,y,17f,4f,SHADOW)
            bead(tip-7*d,y,14f,2f,ink)
            bead(tip,y,3f,3f,PEARL)
            for(s in -1..1 step 2) {
                bead(tip-3*d,y+2*s,4f,2f,ink)
                bead(tip-6*d,y+4*s,4f,2f,ink)
            }
        }

        for(d in -1..1 step 2) {
            val wing=if(animate)(t*8/30+if(d<0)0 else 3)%8 else 2
            val bx=ox+d*(49+arc*6)*q
            val by=oy+(54+5*arc+(kotlin.math.abs(wing-4)-2))*q
            EchohoverArt.draw(b,bx,by,wingSize,d>0,8+wing)
            turn(d*(39f+if(ready)4*pulse else 0f),-13f,d,if(ready)GOLD else SOFT)
            turn(d*(18f-if(ready)0f else 5*pulse),base-13,-d,if(ready)SOFT else MINT)
            // The call falls from the muzzle to the outside of the
            // landing marks. Leave both the boots and shaft unobscured.
            for(i in 0..2) {
                val size=if(i==t%40*3/40)3f else 2f
                bead(d*(43f-5*i),67+(base-82)*(i+1)/4,size,size,if(size>2)PEARL else call)
            }
            bead(d*11f,base-2,8f,2f,call)
            bead(d*14f,base-4,2f,4f,PEARL)
        }

        // Two crests climb through the single dry column. A fixed sample
        // keeps the complete instruction visible with motion disabled.
        val rise=if(ready)(t%40)*.55f else 11f
        for(i in 0..1) {
            val y=22f-22*i-rise
            val ink=if(ready)GOLD else SOFT
            bead(0f,y,4f,3f,if(ready)PEARL else MINT)
            for(d in -1..1 step 2) {
                bead(d*3f,y+2,4f,3f,ink)
                bead(d*6f,y+4,4f,3f,ink)
                bead(d*9f,y+6,3f,2f,ink)
            }
        }
        return true
    }

    companion object {
        const val LIMIT=2*(EchohoverArt.LIMIT+7+7+3+2)+2*7
        private const val SHADOW=0xb226173a.toInt()
        private const val PEARL=0xfffff6e2.toInt()
        private const val MINT=0xff86f3ed.toInt()
        private const val GOLD=0xffffc65f.toInt()
        private const val SOFT=0xb8cba9f4.toInt()

        fun read(p:IntArray):Belfry? {
            if(p.size!=28 || p[15]!=0x42464c31)return null
            val x=p[16]
            val lip=p[17]
            val floor=p[18]
            if(x !in -65534..65533 || lip !in -4094..4092 || floor !in -4091..4095 ||
                floor-lip !in 3..4 || p[19]!=x-2 || p[20]!=x+2 || p[21]!=lip-1 ||
                p[22] !in 0..239 || p[23] !in 0..1 ||
                p[24]!=0 || p[25]!=0 || p[26]!=0 || p[27]!=0)return null
            return Belfry(x,lip,floor,p[22],p[23]==1)
        }
    }
}
