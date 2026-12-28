// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Read the current boss shot and guard receipt. The flight, collision
 * checks and opening belong to the same Rust step as the warning. */
internal object Recurve {
    private const val LEFT=1 shl 20
    fun age(s:RootsPanel):Int {
        val word=s.castWord
        val flight=word ushr 4 and 255
        val burst=word ushr 12 and 15
        if(word and 15 !in 1..2 || flight>47 || burst>12 || word ushr 16==0 ||
            burst!=0 && (flight==0 || flight>32))return -1
        return if(burst==0)flight else (flight+12-burst).takeIf { it<8 } ?: -1
    }

    fun caught(s:RootsPanel):Int {
        val age=s.focusWord ushr 16 and 15
        return if(age in 1..8 && s.guarding in 11..23 && s.guardRest>=s.guarding &&
            s.focusWord ushr 21==0 && s.skillKind in 1..2)age else 0
    }

    // Always leave room for the imminent boss warning and parry.
    fun cue(s:RootsPanel?,phase:Int,remaining:Int):String? {
        if(s==null || s.dead || phase!=1 || remaining<=24)return null
        if(caught(s)>0)return "Caught   /   Guard recovers sooner"
        if(s.guardRest!=0 || age(s) !in 33..47)return null
        return "Returning   /   Guard on contact"
    }

    fun layer(base:TrailPose,s:RootsPanel?,enabled:Boolean):TrailPose {
        if(!enabled || s==null || s.dead || s.crouched || s.riding || s.hooked ||
            base!=TrailPose.NORMAL && !base.guard)return base
        val age=age(s)
        val grip=caught(s)
        val index=when {
            age in 0..7 && !base.guard -> age/2
            grip>0 -> if(grip>4)6 else 7
            age in 33..47 -> if(age<41)4 else 5
            else -> return base
        }
        return TrailPose.entries[TrailPose.RECURVE_0.ordinal+index]
    }

    fun left(s:RootsPanel,p:TrailPose,fallback:Boolean):Boolean {
        if(p.recurveStep in 6..7)return s.focusWord and LEFT!=0
        val vx=s.castWord shl 8 shr 24
        return if(vx==0)fallback else if(p.recurveStep in 4..5)vx>0 else vx<0
    }

    // Split the amber catch ring around the fitted glove. Never spend
    // critical HUD space to advertise a catch.
    fun ring(b:LumenQuadBatch,p:TrailPose,s:RootsPanel,x:Float,y:Float,u:Float,left:Boolean) {
        if(p.recurveStep !in 6..7 || !b.canFitScene(8) || u<=0f || !u.isFinite())return
        val beat=caught(s)
        if(beat==0)return
        val scale=u/32f
        val cx=x+(if(left)-1 else 1)*(11.5f+p.handX)*scale
        val cy=y+(.5f+p.handY)*scale
        val r=(14-beat)*scale
        for(side in -1..1 step 2){
            val a=cx+side*r
            val d=cy+side*r
            b.rect(a-scale,cy-3*scale,a+scale,cy+3*scale,0xffffbd65.toInt())
            b.rect(cx-3*scale,d-scale,cx+3*scale,d+scale,0xff98ffde.toInt())
            for(sign in -1..1 step 2) {
                val l=cx+side*r*.72f
                val t=cy+sign*r*.72f
                b.rect(l-scale,t-scale,l+scale,t+scale,0xfffff4cb.toInt())
            }
        }
    }
}
