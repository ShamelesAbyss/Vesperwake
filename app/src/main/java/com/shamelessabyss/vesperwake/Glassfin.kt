// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.sin

/** A blind glassfin under the Siltbell float. The cast owns both full
 * water cells and the bite signal. Only the swimming stroke lives here. */
internal object Glassfin {
    private const val SWIM=43
    private const val OPEN=4
    private const val PEARL=0xfffff8cf.toInt()
    private const val ICE=0xffacfef5.toInt()
    private const val GOLD=0xffffb659.toInt()

    fun draw(b:LumenQuadBatch,x:Float,surface:Float,u:Float,tick:Long,side:Int,ready:Boolean) {
        if(side!=1 && side!=-1 || tick<0 || !x.isFinite() || !surface.isFinite() ||
            !u.isFinite() || u<=0f || !b.canFitScene(if(ready)SWIM+OPEN else SWIM))return
        // Positive local X runs from the nose towards the adjacent cell.
        // At rest (tick zero) keep the fork spread and the lure suspended.
        val a=(tick%240)*.02617994f
        val stroke=sin(8*a)
        val sway=sin(2*a)
        val slip=sin(3*a)
        val q=u/32f
        val step=side*q
        val nose=x+step*(if(ready)1.5f+.55f*sway else 10f+8f*sin(a))
        val axis=surface+q*(if(ready)17.5f+.45f*slip else 20f+slip)
        fun pane(l:Float,t:Float,r:Float,d:Float,ink:Int,end:Int=ink) {
            val left=nose+step*(if(side>0)l else r)
            val right=nose+step*(if(side>0)r else l)
            b.gradient(left,axis+q*t,right,axis+q*d,ink,end)
        }
        // Two lobes of the fork lag behind the tail joint. A small dark
        // wedge of open water separates their opal tips through the flick.
        val flex=if(ready)2f else 0f
        val joint=stroke*1.25f+flex
        val tail=sin(8*a-.7f)*2f+flex
        pane(18f,joint-2f,24f,joint+2f,0xbd8beff0.toInt(),0xbd8069c4.toInt())
        for(i in 0..1) {
            val upper=i==0
            val lo=if(upper)tail-5f else tail+1f
            pane(22f,if(upper)joint-3.5f else joint,26f,if(upper)joint else joint+3.5f,0xc579bcdf.toInt())
            pane(24f,lo,28f,lo+4f,0xdf8ef6ec.toInt(),0xa68465ca.toInt())
            val tip=if(upper)lo-1f else lo+3f
            pane(27f,tip,29f,tip+2f,if(upper)ICE else 0xffef9bb7.toInt())
        }
        // A comb folded out of the same membrane as the belly fan.
        val back=if(ready)1f else 0f
        pane(10f,-7f+back,16f,-3f+back,0xd5bc9bff.toInt(),0x825978bf.toInt())
        pane(14f,-9f+back,18f,-5f+back,0xf2adeefc.toInt(),0xbc876cd3.toInt())
        pane(16f,-5f+back,19f,-2f+back,0xb87edbef.toInt())
        pane(10f,4f,14f,7f,0xaf8357bd.toInt(),0xc3eb94b6.toInt())
        pane(13f,6f,16f,8f,0xc3ffbcad.toInt())

        // Narrow luminous edges, translucent glass down to a violet keel.
        val lift=if(ready)-2f else 0f
        pane(2f,-3f+lift,6f,4f+lift,0xf5c1fff3.toInt(),0xcc3b8bb0.toInt())
        pane(5f,-5f,11f,5f,0xf8bafff4.toInt(),0xb44b88b3.toInt())
        pane(11f,-4f,16f,5f,0xac81eae9.toInt(),0x70715bc7)
        pane(16f,-3f+back,19f,4f+back,0xb471dde0.toInt(),0x776b71ba)
        pane(19f,-2f+joint,21f,3f+joint,0xc3a2eaf4.toInt(),0x826e7ad3.toInt())
        pane(6f,4f,14f,6f,0xeba6c7f5.toInt(),0xe96da2cf.toInt())
        pane(6f,-5f,13f,-4f,ICE)
        pane(13f,-4f,16f,-3f,0xff73e5df.toInt())
        // The spine shines through four short golden vertebrae.
        pane(8f,-1f+back,21f,2f+back,0x945e3d66.toInt())
        pane(8f,back,21f,1f+back,0xfff08741.toInt())
        repeat(4) { n->
            val k=9f+3f*n
            pane(k,-1f+back,k+1.7f,2f+back,PEARL,GOLD)
        }
        pane(15f,2f+back,16.5f,3.5f+back,GOLD)
        // No pupil. A slash at the gill and the opening underjaw read
        // against the hook even when animation is disabled.
        pane(0f,-1f+lift,4f,1f+lift,ICE)
        pane(1f,1f+lift,5f,3f+lift,0xe9323059.toInt())
        val lip=if(ready)1f else 2f
        pane(0f,lip,4f,lip+1.5f,if(ready)PEARL else ICE)
        pane(2f,lip+1f,6f,lip+2.5f,0xff92e8df.toInt())
        pane(6f,-2f,8f,2f,0xf02b637f.toInt())
        pane(7f,2f,10f,4f,0xff84f5e9.toInt())
        pane(9f,3f,12f,5f,0xcdf3fff6.toInt())

        // Luminous fishing filament, with the droplet on the free end.
        // It unfolds into a warm crown only on the real catch offer.
        val bulb=if(ready)-1.5f else -.5f+.8f*slip
        val ray=if(ready)GOLD else ICE
        pane(6f,-10f,7.5f,-5f,0xff64e7cf.toInt(),0xff518ba9.toInt())
        pane(4f,-12f,7f,-10f,ICE)
        pane(bulb,-13f,5f,-11.5f,ray)
        pane(bulb-1f,-12f,bulb+1f,-10f,ray)
        if(ready) {
            pane(bulb-7f,-11f,bulb+7f,-5f,0x28ff8d33,0x06f58b53)
            pane(bulb-6f,-12f,bulb-4f,-8f,PEARL,GOLD)
            pane(bulb+4f,-12f,bulb+6f,-8f,PEARL,GOLD)
            pane(bulb-4f,-8f,bulb+4f,-6f,GOLD)
        }
        pane(bulb-3f,-12f,bulb+3f,-4f,if(ready)0x32ff8e52 else 0x2556fff4,0x0367acdc)
        pane(bulb-4f,-11f,bulb+4f,-6f,if(ready)0x3fff8552 else 0x2056fff4,0x0aece6e9)
        pane(bulb-2f,-10f,bulb+2f,-7f,PEARL,ray)
        pane(bulb-1f,-7f,bulb+1f,-6f,ray)
        pane(bulb-1f,-10f,bulb+.5f,-8f,0xffffffff.toInt())
    }
}
