// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** The same 32-pixel tile as the Surveyor. The split is in the texture,
 * never in the rider's transform. Floor and facing come from live movement.
 * Native twins in eidolith_bridle.hpp are checked by BridleGallery. */
internal object BridleArt {
    const val LIMIT=2
    private val heights=intArrayOf(21,22,22,21, 20,21,22,23,22,21,20,19, 22,23,21,17)
    // Left edges of the upper 16 cuts, then the lower 16.
    private val lefts=intArrayOf(
        912,1012,1112,1212, 814,914,1014, 1260,1360,1460,1560,1660,
        520,620, 970,1070,1170,1270,1370,1470,1570,1670,
        520,620,720, 1137,1237,1337,1437,1537,1637, 970
    )
    private fun top(i:Int)=when {
        i<4 -> 2
        i<12 -> 134
        i<22 -> 213
        else -> 298
    }

    /** Saddle contact in pixels above the hoof plane. */
    fun seat(frame:Int)=heights.getOrElse(frame){heights[0]}

    fun draw(b:LumenQuadBatch,x:Float,floor:Float,u:Float,left:Boolean,frame:Int):Boolean {
        if(frame !in heights.indices || !b.artReady || !b.canFitScene(LIMIT) ||
            !x.isFinite() || !floor.isFinite() || u !in 1f..2048f)return false
        val l=x-(if(left)54 else 42)*u/32f
        val r=x+(if(left)42 else 54)*u/32f
        val middle=floor-u
        if(l>=r || middle>=floor)return false
        for(half in 0..1) {
            val i=frame+half*16
            val s=lefts[i]/512f
            val t=top(i)/512f
            val e=s+96/512f
            b.textured(l,if(half==0)middle-u else middle,r,if(half==0)middle else floor,
                if(left)e else s,t,if(left)s else e,t+32/512f,-1,LumenQuadBatch.TEX_SCENE)
        }
        return true
    }
}
