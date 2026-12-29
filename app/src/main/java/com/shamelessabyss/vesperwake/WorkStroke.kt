// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** One read-only visual receipt. Replace it immediately on a newer
 * command. No action queue, delayed edit, predicted bite or save data. */
internal class WorkStroke private constructor(
    private val session:Long,private val input:Long,private val mode:Long,
    private val start:Long,private val span:Int,val left:Boolean,
    val x:Int,val y:Int,private val kind:Int,val upgraded:Boolean,
    val overhead:Boolean=false,private val centered:Boolean=false,val sounding:Boolean=false,
    private val supportY:Double=Double.NaN,
) {
    fun matchesTarget(tx:Int?,ty:Int?,progress:Float)=
        kind!=PICK || progress>0 && tx==x && ty==y
    // Resolve dead-center vertical cuts on the draw thread, using the last
    // walking direction without copying presentation state into simulation.
    fun facesLeft(walkingLeft:Boolean)=if(centered)walkingLeft else left
    val axe get()=kind==CHOP
    val placing get()=kind==SET_LOW || kind==SET_HIGH

    // Mining removes the support before the render snapshot reads footing.
    // Only the impact cel can survive that edit, never a jump or a fall.
    fun footing(grounded:Boolean,tick:Long,heroX:Double,heroY:Double)=grounded ||
        (supportY==heroY && kotlin.math.abs(heroX-(x+.5))<.08 &&
            start>=0 && tick>=start && tick-start<2)

    fun live(sid:Long,generation:Long,revision:Long,tick:Long)=session>0 &&
        session==sid && generation==input && revision==mode && start>=0 &&
        tick>=start && tick-start<span

    fun pose(tick:Long):TrailPose {
        if(tick<start || start<0 || tick-start>=span)return TrailPose.NORMAL
        val age=(tick-start).toInt()
        val offset=when(kind) {
            // The first three frames align with actual work. A successful
            // cut owns contact, even for a one-tick moss seam.
            CUT -> 3+age*3/span
            PICK -> (age*6/span).coerceIn(0,5)
            CHOP -> age*6/span
            SET_HIGH -> 9+age*3/span
            else -> 6+age*3/span
        }
        val first=when {
            overhead -> TrailPose.ZENITH_0
            sounding -> TrailPose.SOUND_0
            else -> TrailPose.LIFT_TOOL
        }
        return TrailPose.entries[first.ordinal+offset]
    }

    companion object {
        private const val PICK=0
        private const val CUT=1
        private const val CHOP=2
        private const val SET_LOW=3
        private const val SET_HIGH=4

        fun pick(prior:WorkStroke?,sid:Long,input:Long,mode:Long,tick:Long,
                 heroX:Double,x:Int,y:Int,done:Boolean,upgraded:Boolean,
                 heroY:Double=Double.NaN,supported:Boolean=false):WorkStroke {
            val dx=x+.5-heroX
            val rise=heroY-(y+.5)
            val high=rise.isFinite() && rise>=.75 && kotlin.math.abs(dx)<=rise
            val low=rise.isFinite() && rise<=-.75 && kotlin.math.abs(dx)<=-rise
            val center=(high || low) && kotlin.math.abs(dx)<.08
            val left=dx<0
            if(!done && prior!=null && prior.kind==PICK && prior.live(sid,input,mode,tick) &&
                prior.x==x && prior.y==y && prior.upgraded==upgraded && prior.overhead==high && prior.sounding==low &&
                prior.centered==center && (center || prior.left==left))return prior
            // Use the same swept-sole tolerance as TrailPose.plantedY.
            val supportY=if(done && supported && center && low &&
                kotlin.math.abs(heroY+.72-y)<=.0046)heroY else Double.NaN
            return WorkStroke(sid,input,mode,tick,if(done)6 else 12,left,
                x,y,if(done)CUT else PICK,upgraded,high,center,low,supportY)
        }

        fun chop(sid:Long,input:Long,mode:Long,tick:Long,heroX:Double,p:IntArray):WorkStroke? {
            if(p.size!=28 || p[9] !in 1..2 || p[17] !in 2..3)return null
            return WorkStroke(sid,input,mode,tick,if(p[9]==2)8 else 12,
                p[15]+.5<heroX,p[15],p[16],CHOP,p[9]==2)
        }

        fun place(sid:Long,input:Long,mode:Long,tick:Long,heroX:Double,heroY:Double,x:Int,y:Int)=
            WorkStroke(sid,input,mode,tick,9,x+.5<heroX,x,y,
                if(y+.5<heroY)SET_HIGH else SET_LOW,false)
    }
}
