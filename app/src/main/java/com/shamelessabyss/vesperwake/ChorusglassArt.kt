// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs
import kotlin.math.min

/** One continuous CHR1 span. The rose sits in the seven guaranteed bays.
 * The shoulders stop at the last measured column, even on a cut strand. */
internal object ChorusglassArt {
    const val LIMIT=48
    // Windows in eidolith_chorusglass.hpp on the combined scene texture.
    private val xs=intArrayOf(1518,1718,514,570,655,743,1624,1702,826,854,882,1310)
    private val ys=intArrayOf(332,60,2,2,2,53,2,2,2,2,2,2)

    fun draw(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,
             reading:Chorusglass,animate:Boolean):Boolean {
        if(!b.artReady || !b.canFitScene(LIMIT) || !mx.isFinite() || !my.isFinite() ||
            mx<=0 || my<=0 || !cx.isFinite() || !cy.isFinite() || u !in 1f..2048f)return false
        val r=reading
        val x=mx+((r.x+.5-cx)*u).toFloat()
        val y=my+((r.y-cy)*u).toFloat()
        if(!x.isFinite() || !y.isFinite() || x+6.5f*u<=0 || x-6.5f*u>=2*mx ||
            y+u<=0 || y-23*u>=2*my)return false
        val before=b.count
        val live=r.stage!=4 && r.iron and 0xc0==0xc0
        val lit=if(live)Integer.bitCount(r.lamps) else 0
        val beat=if(animate)r.phase else 48
        val pulse=120-abs(120-beat)

        // Project directly from local tile edges. Every cut belongs either to
        // one column or the unobstructed common volume above the lamp seats.
        fun put(i:Int,l:Float,t:Float,e:Float,d:Float,alpha:Int,flip:Boolean=false,rgb:Int=0xffffff) {
            val a=x+l*u
            val c=x+e*u
            val top=y+t*u
            val bot=y+d*u
            if(c<=0 || a>=2*mx || bot<=0 || top>=2*my || a>=c || top>=bot || alpha<=0)return
            val s=xs[i]/512f
            val v=ys[i]/512f
            val end=s+(if(i<2)64 else 24)/512f
            val low=v+when(i) { 1->36; in 6..7->48; in 8..11->24; else->64 }/512f
            b.textured(a,top,c,bot,if(flip)end else s,v,if(flip)s else end,low,
                (alpha shl 24) or rgb,LumenQuadBatch.TEX_SCENE)
        }
        // Narrow lancets form a second arcade. No art crosses either
        // target cell, even before the first lamp has been hung.
        var blooms=0
        for(i in 0..12) {
            if(r.floor(i)==Int.MIN_VALUE)continue
            val col=(i-6).toFloat()
            val floor=(r.floor(i)-r.y).toFloat()
            val offset=abs(i-6)
            if(offset!=3) {
                val stop=if(offset==2)-3f else floor
                put(5,col-.5f,-6.25f+(i%3)*.42f,col+.5f,stop,144+lit*18)
            }
            if(offset!=2 && r.floorLights and (1 shl i)!=0 && blooms<4) {
                put(8,col-.5f,floor-1.13f,col+.5f,floor,205,i%2==0)
                blooms++
            }
        }
        put(11,-2.65f,-8.98f,2.65f,-3.6f,104+lit*42+pulse/2,false,0x9972ff)
        for(i in 0..1) {
            val l=if(i==0)-3.5f else 2.5f
            val floor=(r.floor(if(i==0)3 else 9)-r.y).toFloat()
            put(4,l,-6.06f,l+1f,floor,239,i==1)
            val edge=if(i==0)-3.5f else 0f
            put(1,edge,-8.96f,edge+3.5f,-5.48f,245,i==1)
        }
        put(0,-1.85f,-8.04f,1.85f,-4.34f,175+40*lit)
        put(11,-1.2f,-7.39f,1.2f,-4.99f,30+lit*(23+pulse/2),false,0x74efff)
        for(i in 0..12) {
            if(r.roof(i)==Int.MIN_VALUE)continue
            val col=i-6f
            val roof=(r.roof(i)+1-r.y).toFloat()
            val bright=r.roofLights and (1 shl i)!=0
            val variant=(i*7+r.x) and 3
            val limit=when(abs(i-6)) { 0,1 -> -7.96f; 2 -> -6.55f; else -> -4.3f }
            val bottom=min(limit,roof+1.4f+variant*.45f+(if(bright)1.5f else 0f))
            val cut=if(bright)2 else 6
            put(cut+((i+r.x) and 1),col-.5f,roof,col+.5f,bottom,
                if(bright)255 else 182,variant>=2)
        }
        if(live) {
            for(i in 0..1) {
                val col=if(i==0)-2f else 2f
                val on=r.lamps and (1 shl i)!=0
                put(11,col-.65f,-4.35f,col+.65f,-3f,if(on)202 else 90+pulse,false,
                    if(on)0x47fff1 else 0xff9c56)
                put(if(on)10 else 9,col-.46f,-4.05f,col+.46f,-3f,245)
            }
            if(lit==2) {
                val floor=(r.floor(6)-r.y).toFloat()
                val lift=if(r.stage==3)pulse/540f else 0f
                put(11,-.5f,floor-1.1f,.5f,floor,148,false,0xffaf57)
                put(9,-.43f,floor-1.14f-lift,.43f,floor-lift,255)
            }
        }
        // The paths cross twice a cycle above the work area. Reduced
        // motion fixes them in place and leaves the socket cues intact.
        for(i in 0..3) {
            val phase=(beat+i*60)%240
            val pos=(120-abs(120-phase))/120f
            val a=(pos-.5f)*5.3f
            val h=-3.94f-abs(a)*.68f-(i%2)*.45f
            val size=.26f+.04f*lit
            if(i%2==0)put(11,a-.5f,h-.5f,a+.5f,h+.5f,131,false,0x72fcff)
            put(10,a-size,h-size,a+size,h+size,160+lit*40)
        }
        return b.count>before
    }
}
