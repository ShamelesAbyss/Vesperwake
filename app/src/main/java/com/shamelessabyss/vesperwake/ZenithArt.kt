// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** One grip-centered pick cut, registered to each of six overhead poses.
 * The primary glove stays visible through the binding. Separate iron and
 * mossbound fittings bake on the costume worker, never in the draw loop. */
internal object ZenithArt {
    const val TOP=418
    const val SIZE=48
    private val along=intArrayOf(96,83,74,-45,9,84)
    private val rise=intArrayOf(28,56,-67,-89,-100,-54)
    private const val INK=0xff20192f.toInt()
    private const val LIGHT=0xfffff1bc.toInt()
    private const val GOLD=0xffffb45f.toInt()
    private const val DEEP=0xff823c44.toInt()
    private const val WOOD=0xffe48b4c.toInt()

    // Bell-shaped collar, staggered shoulder and two different cutting edges.
    private val steel=arrayOf(
        "..........###..........",
        "......####gLg####......",
        "....##aallgggllaa##....",
        "...#alLLwwg#glwwwwa#...",
        "..#alwbbbbgLgbbbbbaa#..",
        ".#awb#####ggg####bba#..",
        ".#wb#....#####...#bwa#.",
        "#lb#..............#bw#.",
        "#a#................#wl#",
        "##..................#a#",
        ".....................##"
    )

    fun cut(step:Int,upgraded:Boolean)=222+52*(step+if(upgraded)6 else 0)
    private fun pigment(u:Int,v:Int,fine:Boolean):Int {
        val a=if(fine)0xff206667.toInt() else 0xff44477a.toInt()
        val b=if(fine)0xff0d9282.toInt() else 0xff58699b.toInt()
        val w=if(fine)0xff2cd8b4.toInt() else 0xff86aade.toInt()
        val l=if(fine)0xffc3ffbf.toInt() else 0xffd5f4ff.toInt()
        if(u in 10..20 && v in -11..11) {
            when(steel[20-u][11+v]) {
                '#' -> return INK
                'L' -> return LIGHT
                'g' -> return GOLD
                'w' -> return w
                'b' -> return b
                'a' -> return a
                'l' -> return l
            }
        }
        if(u !in -6..15 || v !in -2..2 || (u in -1..1 && v in -1..1))return 0
        return when {
            u== -6 || kotlin.math.abs(v)==2 -> INK
            u in 11..12 || u== -5 -> if(v<1)GOLD else DEEP
            fine && (u==7 || u==8 && v>=0) -> l
            v== -1 -> WOOD
            v==0 -> if(u%5==0)GOLD else 0xffbd6544.toInt()
            else -> DEEP
        }
    }

    fun bake(pixels:IntArray) {
        for(tier in 0..1)for(step in 0..5) {
            val origin=(TOP+24)*TrailSheet.WIDTH+cut(step,tier==1)+24
            val dx=along[step]
            val dy=rise[step]
            for(y in -24..23)for(x in -24..23) {
                val u=Math.floorDiv(x*dx+y*dy+50,100)
                val v=Math.floorDiv(y*dx-x*dy+50,100)
                pixels[origin+y*TrailSheet.WIDTH+x]=pigment(u,v,tier==1)
            }
        }
    }

    fun draw(b:LumenQuadBatch,pose:TrailPose,sx:Float,sy:Float,u:Float,left:Boolean,upgraded:Boolean):Boolean {
        if(!pose.zenith || !b.canFitScene(1) || !sx.isFinite() || !sy.isFinite() || u !in 1f..2048f)return false
        val origin=cut(pose.zenithStep,upgraded)
        val l=origin*TrailSheet.U
        val r=(origin+SIZE)*TrailSheet.U
        val scale=u/32
        val x=sx+scale*(if(left) -12-pose.handX-23 else 11+pose.handX-24)
        val y=sy+scale*(pose.handY-24)
        b.textured(x,y,x+SIZE*scale,y+SIZE*scale,if(left)r else l,TOP*TrailSheet.V,
            if(left)l else r,(TOP+SIZE)*TrailSheet.V,-1,
            LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL)
        return true
    }
}
