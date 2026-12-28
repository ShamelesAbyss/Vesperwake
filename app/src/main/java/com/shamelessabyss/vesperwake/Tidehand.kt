// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Same-tick Market offer plus the existing idle RRT1 shot channel.
 * No local bite prediction or hold timer. */
internal object Tidehand {
    fun visible(kit:RootsPanel,ids:ShortArray?,left:Int,top:Int,cols:Int,px:Double,py:Double,
                mx:Float,my:Float,cx:Double,cy:Double,u:Float):Boolean {
        val q=kit.tide ?: return false
        if(ids==null || q.size!=28 || !u.isFinite() || u<=0f)return false
        val col=kotlin.math.floor(px).toInt()+(q[27] ushr 12 and 7)-2
        val row=kotlin.math.round(py+.72).toInt()+(q[27] ushr 15 and 3)-1
        val center=mx+(col+.5-cx).toFloat()*u
        val edge=my+(row-cy).toFloat()*u
        return center>=u*.5f && center+u*.5f<=2*mx && edge>=0f && edge+u<=2*my &&
            OceanLine.fill(ids,left,top,cols,col,row)>=4
    }

    fun pose(kit:RootsPanel,grounded:Boolean,enabled:Boolean,animate:Boolean=true):TrailPose? {
        if(!enabled || !grounded || kit.dead || kit.crouched || kit.hooked || kit.riding ||
            kit.guarding!=0 || kit.castX !in 601..612 || kit.castY!=0 || kit.castWord!=0 ||
            (kit.page!=0 && kit.page!=3))return null
        val q=kit.tide ?: if(kit.page==3)kit.p else return null
        if(q.size!=28 || q[0]!=RootsPanel.QUERY || q[7] !in 1..100)return null
        val f=q[27]
        val dx=(f ushr 12 and 7)-2
        if(f and 768!=768 || dx==0 || dx !in -2..2 || (f ushr 15 and 3)==3 ||
            (kit.castX>=609)!=(f and 1024!=0))return null
        // Keep the rod in the hand during reduced motion. The two
        // silhouettes change only when Rust confirms the bite.
        if(!animate)return if(f and 1024!=0)TrailPose.TIDE_10 else TrailPose.TIDE_5
        return TrailPose.entries[TrailPose.TIDE_0.ordinal+kit.castX-601]
    }
}
