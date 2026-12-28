// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Light rises like a shoal swimming against gravity. Only a live SIL1
 * observation can light the socket or show the way back out of the cut. */
internal object Wellrise {
    const val BUDGET=24
    private const val WHITE=0xfff6f6cb.toInt()
    private const val HONEY=0xffffc66a.toInt()
    private const val WATER=0xff69edcf.toInt()
    private const val WAKE=0xbb449cae.toInt()

    // front wall pass only, behind the equipped Hero
    fun draw(b:LumenQuadBatch,mode:Int,remaining:Int,phase:Int,dir:Int,px:Float,py:Float,
             mx:Float,my:Float,u:Float,heroY:Float,animate:Boolean) {
        if(mode !in 1..3 || !b.canFitScene(BUDGET) || u !in 1f..2048f ||
            !px.isFinite() || !py.isFinite() || !heroY.isFinite() || mx<=0 || my<=0)return
        val socket=px+dir*u
        val top=py-3.5f*u
        val shaft=socket+dir*u
        val rising=mode==3
        if(shaft< -2*u || shaft>mx*2+2*u ||
            (if(rising)heroY !in -3*u..2*my+3*u else py< -u || top>2*my+u))return
        val s=u/32f
        val beat=if(animate)phase else 0
        if(!rising) {
            // Four pairs of incised brass corners. Keep the centre clear
            // for the actual placed block and the normal build cursor.
            val edge=if(mode==2)WHITE else HONEY
            val half=if(mode==2)17 else 12+if(beat%48 in 12..35)1 else 0
            for(i in 0..3) {
                val dx=if(i and 1==0)1 else -1
                val dy=if(i<2)1 else -1
                val x=socket+s*dx*half
                val y=top+s*dy*half
                b.rect(x-s*(if(dx>0)6 else 1),y-s,x+s*(if(dx>0)1 else 6),y+s,edge)
                b.rect(x-s,y-s*(if(dy>0)6 else 1),x+s,y+s*(if(dy>0)1 else 6),edge)
            }
        }
        val lit=mode>=2
        val count=if(rising)3 else 2
        for(i in 0 until count) {
            val t=when {
                !animate -> i*24+10
                rising -> (64-remaining+i*16)%48*3/2
                else -> (beat*3/5+i*36)%72
            }
            // Keep moving fins to either side of the Hero's silhouette.
            val side=if(i and 1==0)dir else -dir
            val weave=if(animate)kotlin.math.abs((t%24)-12)/3-2 else 0
            val x=when {
                rising -> shaft+s*side*(13+weave)
                lit -> shaft+s*side*(10+weave)
                else -> socket+s*side*(3+weave)
            }
            val y=when {
                rising -> heroY+s*(52-t)
                lit -> py-s*(8+t*2)
                else -> py-s*(7+t)
            }
            val tail=if(animate && t%12<6)1 else -1
            val gold=lit && i==0
            b.rect(x-3*s,y-2*s,x+3*s,y+4*s,0x63408199)
            b.rect(x-s,y-4*s,x+s,y+3*s,if(gold)HONEY else WATER)
            b.rect(x-2*s,y-2*s,x+2*s,y+s,if(gold)HONEY else WATER)
            b.rect(x-s,y-3*s,x+s,y-s,WHITE)
            b.rect(x+(tail-1)*s,y+3*s,x+(tail+1)*s,y+5*s,WAKE)
            b.rect(x+(tail*2-2)*s,y+5*s,x+(tail*2+2)*s,y+6*s,if(gold)HONEY else WATER)
            b.rect(x-3*s,y+s,x-2*s,y+3*s,WAKE)
            b.rect(x+2*s,y+s,x+3*s,y+3*s,WAKE)
        }
    }
}
