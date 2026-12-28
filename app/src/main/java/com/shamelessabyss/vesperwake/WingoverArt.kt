// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** The five aerial cuts borrow the Hook's existing Foundry frames. The
 * leading hand slides up the haft as the edge swings back to level.
 * Offsets are in right-facing Hero texels, relative to the body center. */
internal object WingoverArt {
    private class Cut(val frame:Int,val gripX:Int,val gripY:Int,val tipX:Int,val tipY:Int)
    private val plunge=Cut(13,3,-7,45,28)
    private val stoop=Cut(14,5,-5,44,24)
    private val sweep=Cut(15,7,-4,46,18)
    private val lift=Cut(16,9,-3,47,12)
    private val level=Cut(17,11,-2,47,-1)

    private fun cut(p:TrailPose)=when(p) {
        TrailPose.PLUNGE -> plunge
        TrailPose.STOOP -> stoop
        TrailPose.SAIL_2 -> sweep
        TrailPose.SAIL_1 -> lift
        TrailPose.SAIL_0 -> level
        else -> null
    }
    fun fits(p:TrailPose)=cut(p)!=null
    fun tipX(p:TrailPose)=checkNotNull(cut(p)).tipX
    fun tipY(p:TrailPose)=checkNotNull(cut(p)).tipY

    fun draw(b:LumenQuadBatch,p:TrailPose,x:Float,y:Float,s:Float,left:Boolean) {
        val a=checkNotNull(cut(p))
        ArsenalArt.hook(b,x,y+(p.handY-a.gripY)*s,s,left,a.frame,11+p.handX-a.gripX)
        // Keep the fitted knuckles in front of the shaft. The cut is
        // entirely inside this pose, including at maximum extension.
        val l=(TrailSheet.left(p)+25+p.handX)*TrailSheet.U
        val r=l+7*TrailSheet.U
        val t=(TrailSheet.top(p)+22+p.handY)*TrailSheet.V
        val x0=x+(if(left)-16-p.handX else 9+p.handX)*s
        val y0=y+(p.handY-2)*s
        b.textured(x0,y0,x0+7*s,y0+5*s,if(left)r else l,t,if(left)l else r,t+5*TrailSheet.V,
            -1,LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL)
    }
}
