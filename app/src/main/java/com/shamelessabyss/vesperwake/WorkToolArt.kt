// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Pixel runs about the centre of the forward glove, in 32px Hero units.
 * Build once. The caller supplies the stroke phase and retains the old tool
 * when a complete set of runs would spend the HUD reserve. */
internal object WorkToolArt {
    private const val LIMIT=36
    private const val INK=0xff201b35.toInt()
    private const val BARK=0xff9e5253.toInt()
    private const val OAK=0xffdb884e.toInt()
    private const val GOLD=0xffffbc57.toInt()
    private const val LIGHT=0xfffff2ba.toInt()

    private class Cel(private val step:Int,axe:Boolean,private val moss:Boolean) {
        val runs=IntArray(LIMIT*5)
        private var lift=0
        var count=0
            private set
        private val shadow=when {
            axe -> 0xff83364a.toInt()
            moss -> 0xff196679.toInt()
            else -> 0xff465180.toInt()
        }
        private val facet=when {
            axe -> 0xffe06039.toInt()
            moss -> 0xff1fc5a7.toInt()
            else -> 0xff839ed0.toInt()
        }
        private val edge=when {
            axe -> 0xffffb460.toInt()
            moss -> 0xff82ffca.toInt()
            else -> 0xffcaf0fa.toInt()
        }

        init {
            // Contact and follow-through are quarter turns of the high
            // grips. The returning hatchet needs its own forward beard.
            when(step) {
                1,3 -> {
                    upright()
                    if(axe)beard() else beak()
                    ferrule(0,-16)
                }
                2 -> {
                    diagonal()
                    if(axe)diagonalBeard() else diagonalBeak()
                    ferrule(11,-11)
                }
                else -> {
                    leaning()
                    // The wrist rolls over on the low stroke. Keep the edge
                    // one pixel above the standing row at the new hand height.
                    if(step==4)lift=3
                    if(axe) {
                        if(step==5)returningBeard() else leaningBeard()
                    } else leaningBeak()
                    ferrule(7,-14)
                }
            }
            // Far knuckle and two wrapped fingers over the handle.
            box(-2,-2,5,4,INK)
            box(-2,-1,4,3,BARK)
            box(-1,-1,3,2,GOLD)
            check(count<=LIMIT)
        }

        private fun box(x:Int,y:Int,w:Int,h:Int,c:Int) {
            val i=count++*5
            runs[i]=x
            runs[i+1]=y
            runs[i+2]=x+w
            runs[i+3]=y+h
            runs[i+4]=c
        }
        private fun run(x:Int,y:Int,w:Int,h:Int,c:Int) {
            when(step) {
                3,4 -> box(-y-h,x-lift,h,w,c)
                5 -> box(-y-h,-x-w,h,w,c)
                else -> box(x,y,w,h,c)
            }
        }

        private fun upright() {
            run(-2,-18,4,25,INK)
            run(-1,-15,2,21,BARK)
            run(-1,-15,1,20,OAK)
            run(-1,-12,2,2,GOLD)
            run(-1,-11,1,1,LIGHT)
            run(-1,-9,2,1,INK)
            run(-1,-6,2,2,INK)
            run(-2,5,4,2,INK)
            run(-1,5,2,1,GOLD)
        }
        private fun leaning() {
            for(k in -3..7 step 2)run(k-2,-2*k-3,5,6,INK)
            for(k in -3..7 step 2)run(k-1,-2*k-2,3,4,OAK)
            run(-4,6,3,1,GOLD)
            run(3,-10,3,2,GOLD)
            if(!moss)run(2,-6,2,1,BARK)
        }
        private fun diagonal() {
            for(k in -4..10 step 2)run(k-2,-k-2,4,4,INK)
            for(k in -4..8 step 2)run(k-1,-k-1,3,3,OAK)
            run(6,-8,3,2,GOLD)
        }

        // Cold steel or jade. The spine rises over the eye, then
        // sweeps down to a long tooth opposite the short spade.
        private fun beak() {
            run(-5,-19,10,6,INK)
            run(-8,-18,15,5,INK)
            run(-10,-17,3,6,INK)
            run(6,-17,3,6,INK)
            run(8,-14,2,5,INK)
            run(-9,-16,17,2,shadow)
            run(-7,-17,14,2,facet)
            run(-5,-18,10,2,facet)
            run(-9,-16,2,4,facet)
            run(6,-16,2,4,facet)
            run(8,-13,1,3,edge)
            run(-5,-18,10,1,edge)
            run(-7,-17,3,1,edge)
            run(4,-17,3,1,edge)
            run(-9,-16,2,1,LIGHT)
            run(6,-16,2,1,LIGHT)
            run(-9,-12,2,1,edge)
            if(moss) {
                run(-2,-21,4,3,shadow)
                run(-1,-22,2,4,edge)
                run(-1,-22,1,2,LIGHT)
            }
        }
        private fun leaningBeak() {
            run(-1,-18,9,5,INK)
            run(5,-17,7,6,INK)
            run(10,-15,4,6,INK)
            run(12,-12,3,6,INK)
            run(-3,-17,4,3,INK)
            run(-1,-17,8,3,shadow)
            run(6,-15,5,3,facet)
            run(10,-14,3,4,facet)
            run(13,-11,1,4,edge)
            run(-2,-16,3,1,edge)
            run(0,-17,7,1,edge)
            if(moss) {
                run(6,-19,3,3,facet)
                run(8,-20,2,3,edge)
            } else run(3,-16,3,1,facet)
            run(9,-15,3,1,edge)
            run(11,-14,2,1,LIGHT)
        }
        private fun diagonalBeak() {
            run(2,-18,6,3,INK)
            run(6,-17,6,5,INK)
            run(10,-15,5,6,INK)
            run(13,-11,4,6,INK)
            run(14,-7,2,5,INK)
            run(3,-17,5,1,edge)
            run(7,-16,4,3,facet)
            run(11,-14,3,4,facet)
            run(14,-10,2,4,shadow)
            run(15,-8,1,5,edge)
            run(7,-16,3,1,LIGHT)
            if(moss) {
                run(13,-16,2,3,facet)
                run(14,-17,2,2,edge)
            } else run(13,-12,2,2,edge)
        }

        // Copper poll, sweeping cheek and pale stepped cutting edge.
        private fun beard() {
            run(-6,-19,11,7,INK)
            run(3,-21,5,13,INK)
            run(6,-19,4,9,INK)
            run(-5,-18,9,5,shadow)
            run(-5,-18,3,3,facet)
            run(-5,-18,3,1,edge)
            run(3,-19,4,9,facet)
            run(4,-20,3,3,edge)
            run(5,-18,3,7,edge)
            run(7,-18,2,7,LIGHT)
            run(4,-11,3,2,edge)
            run(6,-10,1,1,LIGHT)
            run(3,-15,2,3,shadow)
            run(5,-15,1,2,GOLD)
            run(7,-16,2,2,0xffffffff.toInt())
        }
        private fun leaningBeard() {
            run(1,-19,6,6,INK)
            run(5,-17,8,6,INK)
            run(11,-17,5,7,INK)
            run(9,-12,5,5,INK)
            run(6,-10,5,4,INK)
            run(2,-18,4,4,shadow)
            run(3,-18,2,2,edge)
            run(8,-15,6,5,facet)
            run(12,-16,3,4,edge)
            run(10,-11,3,3,edge)
            run(7,-9,4,2,facet)
            run(14,-14,1,4,LIGHT)
            run(12,-10,2,2,LIGHT)
            run(9,-8,3,1,LIGHT)
        }
        private fun diagonalBeard() {
            run(6,-17,6,6,INK)
            run(9,-14,8,7,INK)
            run(14,-13,5,6,INK)
            run(11,-9,5,5,INK)
            run(7,-7,6,4,INK)
            run(7,-16,4,4,shadow)
            run(8,-16,2,2,edge)
            run(11,-12,6,4,facet)
            run(12,-9,3,4,edge)
            run(8,-6,5,2,facet)
            run(15,-12,3,4,edge)
            run(15,-10,2,3,LIGHT)
            run(10,-5,4,1,LIGHT)
        }
        private fun returningBeard() {
            box(12,-12,6,11,INK)
            box(9,-6,7,9,INK)
            box(6,-5,6,6,INK)
            box(14,-4,5,5,INK)
            box(13,-11,4,4,shadow)
            box(14,-11,3,1,edge)
            box(10,-5,5,6,facet)
            box(7,-4,4,4,edge)
            box(15,-3,3,3,edge)
            box(10,0,5,2,edge)
            box(7,-3,1,2,LIGHT)
            box(9,0,3,1,LIGHT)
            box(12,1,3,1,LIGHT)
        }
        private fun ferrule(x:Int,y:Int) {
            run(x-2,y-2,5,5,INK)
            run(x-1,y-2,3,4,GOLD)
            run(x-1,y-1,2,2,shadow)
            run(x,y-1,1,1,edge)
        }
    }

    private val cels=Array(18) { Cel(it%6,it>=12,it in 6..11) }

    // When only one scene quad remains, keep the earned axe and its edge
    // tint at the glove. Never substitute the mining tool or use HUD space.
    fun hatchet(b:LumenQuadBatch,x:Float,y:Float,u:Float,left:Boolean,upgraded:Boolean) {
        if(!b.canFitScene(1) || !b.artReady)return
        b.fen(FenArt.HATCHET,0,x-u*.55f,y-u*1.12f,u*1.13f,u*1.74f,
            if(upgraded)0xffb6fbde.toInt() else -1,left)
    }

    fun draw(b:LumenQuadBatch,handX:Float,handY:Float,u:Float,left:Boolean,
             step:Int,axe:Boolean,upgraded:Boolean):Boolean {
        if(step !in 0..5 || !(u>=1f && u<=2048f) ||
            !(kotlin.math.abs(handX)<=131072f && kotlin.math.abs(handY)<=131072f))return false
        val cel=cels[step+if(axe)12 else if(upgraded)6 else 0]
        if(!b.canFitScene(cel.count))return false
        val unit=u/32f
        // Hand positions describe a texel centre, rectangles use edges.
        val x=handX+if(left)unit*.5f else -unit*.5f
        val y=handY-unit*.5f
        val a=cel.runs
        var i=0
        while(i<cel.count*5) {
            val l=if(left)-a[i+2] else a[i]
            val r=if(left)-a[i] else a[i+2]
            b.rect(x+l*unit,y+a[i+1]*unit,x+r*unit,y+a[i+3]*unit,a[i+4])
            i+=5
        }
        return true
    }
}
