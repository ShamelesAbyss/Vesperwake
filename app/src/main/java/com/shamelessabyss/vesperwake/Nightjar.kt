// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** NJR1 is a read-only pose from the same native world as the player.
 * A bird and one local wind column have separate fixed visitor budgets. */
internal class Nightjar private constructor(private val pose:Int,private val x:Int,private val y:Int,
    private val facing:Int,private val phase:Int,val action:Int,
    private val column:Int,private val floor:Int,private val side:Int,private val rising:Boolean,
    private val sweep:Int,private val age:Int,private val cutX:Int,private val cutY:Int,private val hand:Int,
    private val openings:Int,private val first:Int,private val second:Int,
    val ledge:Int,private val built:Boolean) {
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
                5->p[6]==0 && p[9]!=0 && p[2]==0 && p[3]==0
                else->false
            }
            if(!valid || p[9] !in -1..1 || p[10] !in 0..1 ||
                p[10]!=0 && (p[9]==0 || p[1]!=1))return null
            if(p[11] !in 0..2 || (p[11]!=0 && (p[12] !in 0..17 ||
                (p[15]!=-1 && p[15]!=1) || (p[11]==1 && p[6]!=1))))return null
            if(p[20] !in 0..1 || p[20]==1 && p[9]==0)return null
            if(p[19]!=0 && (p[19]!=p[9] || p[1]!=1))return null
            if(p[16] !in 0..3 || (p[16]!=0 && p[11]!=1))return null
            for(slot in 0..1) {
                val active=p[16] and (1 shl slot)!=0
                if(if(active)p[17+slot] !in 1..18 else p[17+slot]!=0)return null
            }
            return Nightjar(p[1],p[2],p[3],p[4],p[5],p[6],p[7],p[8],p[9],p[10]==1,
                p[11],p[12],p[13],p[14],p[15],p[16],p[17],p[18],p[19],p[20]==1)
        }
    }

    // The world supplies the whole window. Never count down on HUD frames.
    val diving get()=sweep==1

    // Only a real catch in a natural or built draft lifts the coat.
    // The visible edge, the companion and the reward window are independent.
    val liftBeat get()=if(rising && sweep==0 && action==2)phase%20 else -1
    val liftSide get()=side

    class Opening(val ticks:Int,val rotation:Float) {
        // Directions stay in world space on mirrored and remapped decks.
        val spoken get()=when {
            rotation < -60f -> "Swoop · Aim right, just below level"
            rotation < -18f -> "Swoop · Aim down and right"
            rotation > 60f -> "Swoop · Aim left, just below level"
            rotation > 18f -> "Swoop · Aim down and left"
            else -> "Swoop · Aim straight down"
        }
    }
    fun swoop(scene:LeviathanScene?,lock:PatrolLock?=null,sid:Long=0L):Opening? {
        if(sweep!=1 || scene==null || scene.recovery!=0 || scene.riposte!=0 || scene.evading || openings==0)return null
        for(slot in 0..1) {
            // NJR1 uses the live LEV1 slot order. Rust alone checks
            // current weapon geometry and the solid tiles between us.
            if(openings and (1 shl slot)==0)continue
            val foe=scene.patrol(slot) ?: continue
            if(lock!=null && !lock.pointsAt(sid,foe))continue
            val dx=foe.x-cutX/64.0
            val dy=foe.y-cutY/64.0+.72
            if(foe.hostile && foe.state==7 && dy>0) {
                val left=minOf(18-age,if(slot==0)first else second)
                return Opening(left,Math.toDegrees(kotlin.math.atan2(-dx,dy)).toFloat())
            }
        }
        return null
    }

    // A short-lived native impact is the receipt. A dive, miss, ordinary
    // hit or switched target can never schedule the chime by itself.
    fun interruption(heroX:Double,heroY:Double):NightSound.Voice? {
        if(sweep!=2 || age>6)return null
        val dx=cutX/64.0-heroX
        val dy=cutY/64.0-heroY
        if(dx !in -5.0..5.0 || dy !in -5.0..5.0)return null
        return NightSound.Voice(EidolithNativeRuntime.SOUND_ECHO,7,.53f,dx.toFloat(),dy.toFloat())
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
        if(sweep!=0) {
            val px=mx+((cutX/64.0-cx)*u).toFloat()
            val py=my+((cutY/64.0-cy)*u).toFloat()
            if(px in -2*u..(mx*2+2*u) && py in -u..(my*2+3*u)) {
                val i=b.count*16
                b.rect(px,py,u,age.toFloat(),0,8)
                b.floats[i+4]=(sweep-1).toFloat()
                b.floats[i+5]=hand.toFloat()
                b.floats[i+8]=if(animate)1f else 0f
                b.floats[i+15]=6f
                if(!b.canFitScene(1))return
            }
        }
        if(side!=0 && (pose==5 || b.canFitScene(2))) {
            val px=mx+((column+.5-cx)*u).toFloat()
            val py=my+((floor-cy)*u).toFloat()
            if(px in -2*u..(mx*2+2*u) && py in -u..(my*2+5*u)) {
                val i=b.count*16
                b.rect(px,py,u,phase.toFloat(),0,8)
                b.floats[i+4]=if(rising)1f else 0f
                b.floats[i+5]=side.toFloat()
                b.floats[i+8]=if(animate)1f else 0f
                b.floats[i+15]=if(built)7f else 5f
            }
        }
        if(pose==5)return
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
