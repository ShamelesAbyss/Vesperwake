// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** A level gold edge through the old crossed mark. Only the three
 * numbered cuts of an accepted, signed Reprise can leave this trail. */
internal object RepriseGlint {
    const val LIMIT=32
    private const val PEARL=0xfffff8d6.toInt()
    private const val GOLD=0xffffbf4f.toInt()
    private const val MINT=0xff6dfadc.toInt()
    private const val HONEY=0xffff8445.toInt()

    fun draw(b:LumenQuadBatch,p:TrailPose,word:Int,x:Float,y:Float,u:Float,left:Boolean) {
        val beat=when(p) {
            TrailPose.CROSS_1 -> 0
            TrailPose.CROSS_3 -> 1
            TrailPose.CROSS_5 -> 2
            else -> return
        }
        val d=if(left)-1 else 1
        if(word!=d*(1303-beat) || !b.artReady || !b.canFitScene(LIMIT) ||
            u !in 1f..2048f || x !in -65536f..65536f || y !in -65536f..65536f)return

        // Keep all placements in the blade's pixel grid. The near edge
        // strikes first, then the far edge passes and the near one lifts.
        val q=u/32
        val tip=CrosscutArt.tipX(p,beat==1)
        val line=CrosscutArt.tipY(p,beat==1)
        fun cut(dx:Int,dy:Int,w:Int,h:Int,c:Int) {
            val a=tip+dx
            val l=x+(if(left)-a-w else a)*q
            val t=y+(line+dy)*q
            b.rect(l,t,l+w*q,t+h*q,c)
        }

        // The crossed echo opens around the point, then breaks into
        // four pairs of sea-green flecks outside the moving copper edge.
        for(i in -1..1 step 2)for(j in -1..1 step 2)for(k in 0..2) {
            val reach=2+beat*3+k*2
            val span=if(beat==2)1 else if(k==2)2 else 3
            val c=when {
                beat==2 -> if(k==2)0x6579d9c7 else 0xab79f7da.toInt()
                k==0 -> PEARL
                i==j -> MINT
                else -> 0xff52bdbc.toInt()
            }
            cut(i*reach-span/2,j*reach-span/2,span,span,c)
        }
        if(beat<2) {
            // A short incandescent line with a wider amber penumbra.
            val spread=8+beat*5
            cut(-spread,-2,spread+18+beat*5,5,0x59ff7934)
            cut(-spread-2,-1,spread+22+beat*5,3,GOLD)
            cut(-spread-2,0,spread+26+beat*5,1,PEARL)
            cut(0,-4,1,9,PEARL)
        } else {
            cut(-12,0,8,1,0x89ffbe5a.toInt())
            cut(0,0,17,1,0xd8fff5c8.toInt())
            cut(19,0,4,1,0x97ffb447.toInt())
            cut(26,0,2,1,0x6bff8647)
        }
        // Four fragments peel out of the line. Each splits into a
        // hot grain, a short tail and two cooling pixels on release.
        for(i in 0..3) {
            val s=if(i%2==0)-1 else 1
            val high=i<2
            val dx=if(high)7+beat*6+i*2 else 13+beat*7+(i-2)*2
            val dy=s*(if(high)6+beat*5 else 3+beat*2)
            val hot=if(beat==2)0xd4ffe299.toInt() else PEARL
            val tail=if(beat==2)0x87ff8c48.toInt() else HONEY
            cut(dx-4,dy-s,4,1,tail)
            cut(dx-2,dy,3,2,if(beat==2)tail else GOLD)
            cut(dx,dy,2,if(beat==2)1 else 2,hot)
            cut(dx+3+beat,dy+2*s,1,1,hot)
        }
    }
}
