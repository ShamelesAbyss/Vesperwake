// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** P96 identifies exactly one packed LEV1 actor for this tick. Never pick
 * the nearest enemy or keep an old endpoint when the pair changes. */
internal object Snare {
    fun caught(kit:RootsPanel?,field:LeviathanScene?,enabled:Boolean):PatrolMember? {
        if(!enabled || kit==null || field==null || field.recovery !in 1..15 ||
            kit.dead || kit.riding || kit.hooked || kit.crouched || kit.guarding!=0 ||
            field.riposte!=0 || field.evadeDirection!=0 || kit.castY!=0 || kit.castWord!=0 ||
            !kit.worn.hasKit(15))return null
        val slot=when(abs(kit.castX)-900-field.recovery) {
            0 -> 0
            32 -> 1
            else -> return null
        }
        return field.patrol(slot)?.takeIf { it.hp in 1..40 && it.species in 5..43 &&
            it.species%2==1 && it.species!=15 && it.species!=17 }
    }

    fun stance(base:TrailPose,member:PatrolMember?,recovery:Int):TrailPose {
        if(member==null || recovery !in 1..15 ||
            base!=TrailPose.LUNGE && base!=TrailPose.COIL && base!=TrailPose.NORMAL)return base
        return TrailPose.entries[TrailPose.SNARE_0.ordinal+(15-recovery)/3]
    }

    // A lit link runs in from the hunter. The last loops slacken and fall
    // away before the Hero brings the hook back up. The two endpoints
    // follow the actual dressed weapon and the live actor through the pan.
    const val LIMIT=21
    fun line(b:LumenQuadBatch,pose:TrailPose,member:PatrolMember,rest:Int,left:Boolean,
             sx:Float,sy:Float,mx:Float,my:Float,cx:Double,cy:Double,u:Float) {
        if(!pose.snare || rest !in 4..15 || pose.snareStep!=(15-rest)/3 ||
            u !in 1f..2048f || !b.canFitScene(LIMIT))return
        val d=if(left)-1 else 1
        val s=u/32f
        val hookX=sx+d*SnareArt.tipX(pose)*s
        val hookY=sy+SnareArt.tipY(pose)*s
        val endX=mx+((member.x-cx)*u).toFloat()
        val endY=my+((member.y-cy)*u).toFloat()
        if(!hookX.isFinite() || !hookY.isFinite() || !endX.isFinite() || !endY.isFinite() ||
            (endX-sx)*d !in 1.25f*u..5.75f*u || abs(endY-sy)>u || endX !in 0f..2*mx ||
            endY !in 0f..2*my)return
        val sag=if(rest>=7)2 else (8-rest)*3
        val hot=(rest-6).coerceIn(0,8)
        for(i in 0..8) {
            val t=i*.125f
            val x=hookX+(endX-hookX)*t
            val y=hookY+(endY-hookY)*t+s*sag*4*t*(1f-t)
            val w=if(i and 1==0)2.5f else 1.5f
            b.rect(x-s*(w+1),y-1.5f*s,x+s*(w+1),y+2*s,0xdd282039.toInt())
            b.rect(x-w*s,y-s,x+w*s,y+s,when {
                i==hot -> 0xfffff5bd.toInt()
                i and 1==0 -> 0xffffb45e.toInt()
                else -> 0xff64d4bb.toInt()
            })
        }
        val flare=(rest-10).coerceAtLeast(0)
        if(flare>0)for(i in -1..1) {
            val x=endX+i*(9-flare)*s
            val y=endY-s*(12-flare-abs(i)*2)
            b.rect(x-s,y-2*s,x+s,y+2*s,0xffffebac.toInt())
        }
    }
}
