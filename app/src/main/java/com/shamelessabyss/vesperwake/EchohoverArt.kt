// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** The Pearl bat fits in one 48 by 32 cut on the existing scene page.
 * Frames 0..3 hang from their top centre, 4..7 release, 8..15 fly.
 * x and y are the centre, u is one tile. See eidolith_echohover.hpp. */
internal object EchohoverArt {
    const val LIMIT=1

    fun draw(b:LumenQuadBatch,x:Float,y:Float,u:Float,left:Boolean,frame:Int):Boolean {
        if(!b.artReady || !b.canFitScene(LIMIT) || frame !in 0..15 ||
            !x.isFinite() || !y.isFinite() || u !in 1f..2048f)return false
        val l=x-.75f*u
        val t=y-.5f*u
        val r=x+.75f*u
        val d=y+.5f*u
        if(l>=r || t>=d)return false
        val s=when {
            frame<8 -> 748+54*frame
            frame<13 -> 524+56*(frame-8)
            else -> 808+54*(frame-13)
        }/512f
        val e=s+48/512f
        val v=(if(frame<8)385 else if(frame<13)153 else 209)/512f
        b.textured(l,t,r,d,if(left)e else s,v,if(left)s else e,v+32/512f,
            -1,LumenQuadBatch.TEX_SCENE)
        return true
    }
}
