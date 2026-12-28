// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs
import kotlin.math.hypot

/** Read one solved KINETICS chain. The remaining pull, slack, and tangent
 * are in tile space, so the same hand closes on either side of a fold. */
internal object Highline {
    fun stance(base:TrailPose,kit:RootsPanel?,x:Double,y:Double,dx:Double,dy:Double,
               grounded:Boolean,tick:Long,animate:Boolean):TrailPose {
        if(!animate || (!base.rope && !(grounded && base==TrailPose.NORMAL)) || kit==null || !kit.hooked || kit.dead || kit.riding ||
            kit.crouched || tick<0 || !x.isFinite() || !y.isFinite() ||
            !dx.isFinite() || !dy.isFinite() || abs(dx)>.6 || abs(dy)>.7)return base
        val chain=kit.cord ?: return base
        if(!Mooring.accepts(chain,kit.hookX,kit.hookY))return base
        val horizontal=kit.hookX+.5-x
        val vertical=kit.hookY+.5-y
        val span=hypot(horizontal,vertical)
        if(span !in .2..13.0)return base
        val pull=chain[3]-chain[4]
        // Each accepted wind takes up .85 tile. Map both halves of the
        // ratchet even if another tap extends an unfinished pull.
        if(pull>1) return when(((pull-2)%870)/218) {
            3 -> TrailPose.HIGH_REACH_0
            2 -> TrailPose.HIGH_PULL_0
            1 -> TrailPose.HIGH_REACH_1
            else -> TrailPose.HIGH_PULL_1
        }
        if(grounded)return if(chain[5]>40 || tick%96L>=56)
            TrailPose.HIGH_BRACE_1 else TrailPose.HIGH_BRACE_0
        if(chain[3]/1024.0-span>.32)return if(dy<0)
            TrailPose.HIGH_COIL_0 else TrailPose.HIGH_COIL_1
        val sweep=abs(dx*vertical-dy*horizontal)/span
        if(sweep>.155 || chain[5]>=152)return if(dy<0)
            TrailPose.HIGH_TUCK_0 else TrailPose.HIGH_TUCK_1
        return if(dy<-.01 || (abs(dy)<=.01 && tick%120L<48))
            TrailPose.HIGH_SWING_0 else TrailPose.HIGH_SWING_1
    }

    fun chain(b:LumenQuadBatch,pose:TrailPose,kit:RootsPanel,left:Boolean,
              x:Float,center:Float,planted:Float,u:Float,heroX:Double,heroY:Double):Boolean {
        if(!pose.highline || !kit.hooked || !b.canFitScene(60+64))return false
        val dx=(kit.hookX+.5-heroX).toFloat()*u
        val dy=(kit.hookY+.5-heroY).toFloat()*u
        val gloveX=(if(left)-pose.lineX else pose.lineX)*(u/32f)
        val gloveY=planted-center+pose.lineY*(u/32f)
        return Mooring.draw(b,kit.cord,kit.hookX,kit.hookY,x,center,dx,dy,u,gloveX,gloveY)
    }

    fun left(kit:RootsPanel?,x:Double,prior:Boolean):Boolean {
        val chain=kit?.cord ?: return prior
        if(!kit.hooked || !Mooring.accepts(chain,kit.hookX,kit.hookY))return prior
        val offset=kit.hookX+.5-x
        return if(!offset.isFinite() || abs(offset)<.22 || abs(offset)>13)prior else offset<0
    }
}
