// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** NJR1 is a read-only pose from the same native world as the player.
 * The scene carries one command, never a sprite list or a second flight clock. */
internal class Nightjar private constructor(private val pose:Int,private val x:Int,private val y:Int,
    private val facing:Int,private val phase:Int,val action:Int) {
    companion object {
        const val PAGE=125
        private const val MAGIC=0x4e4a5231
        fun read(p:IntArray):Nightjar? {
            if(p.size!=28 || p[0]!=MAGIC || p[4]!=1 && p[4]!=-1 || p[5] !in 0..239)return null
            val valid=when(p[1]) {
                0->p[6]==1
                1->p[6]==2
                2,3->p[6]==0
                4->p[6] in 0..1
                else->false
            }
            return if(valid)Nightjar(p[1],p[2],p[3],p[4],p[5],p[6]) else null
        }
    }

    /** One soft positional call on a new open-beak pose. Listener applies
     * the same cooldown and combat priority as the other wildlife. */
    fun call(before:Nightjar?,heroX:Double,heroY:Double):NightSound.Voice? {
        if(pose!=3 || before?.pose==3)return null
        val dx=x/64.0-heroX
        val dy=y/64.0-heroY
        if(dx !in -3.0..3.0 || dy !in -5.0..5.0)return null
        return NightSound.Voice(NightSound.CALL,2,.30f,dx.toFloat(),dy.toFloat())
    }

    fun draw(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,animate:Boolean) {
        if(u !in 1f..2048f || !b.canFitScene(1))return
        val sx=mx+((x/64.0-cx)*u).toFloat()
        val sy=my+((y/64.0-cy)*u).toFloat()
        if(sx !in -2*u..(2*mx+2*u) || sy !in -2*u..(2*my+2*u))return
        val at=b.count*16
        b.rect(sx,sy,u,phase.toFloat(),0,8)
        b.floats[at+4]=pose.toFloat()
        b.floats[at+5]=facing.toFloat()
        b.floats[at+8]=if(animate)1f else 0f
        b.floats[at+15]=4f
    }
}
