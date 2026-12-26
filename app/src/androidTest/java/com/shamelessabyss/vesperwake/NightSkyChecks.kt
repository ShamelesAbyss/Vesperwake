// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.Biome
import kotlin.math.abs
import kotlin.math.floor

/** Inspect the actual Android-to-Vulkan panorama commands, including inverse opacity. */
internal object NightSkyChecks {
    private fun road(region:Int, neighbor:Int=0, share:Int=0, session:Long=1, local:Int=3):WaterRoad {
        val page=if(region==0)null else RootsPanel(1,IntArray(28),IntArray(0),IntArray(0),
            horizon=region,neighbor=neighbor,approach=share,sampledRegion=local,zenith=0x264257)
        return WaterRoad(IntArray(28).apply {
            this[10]=local
            this[16]=20
            this[27]=0x54524c31
        },session,scenery=page)
    }

    fun verify() {
        val desert=road(5)
        val grove=road(3)
        val seam=road(5,3,48)
        val otherSide=road(3,5,48)
        val missing=road(0)
        val batch=LumenQuadBatch(256)
        val sky=SkyTransit()
        val unused=IntArray(0)
        fun draw(t:Double,r:WaterRoad,x:Double=0.0,y:Double=20.0,world:Long=7L,
                 wide:Boolean=false,wet:Boolean=false,animate:Boolean=true) {
            batch.clear()
            sky.draw(batch,if(wide)1700 else 720,if(wide)860 else 1420,28f,x,y,
                0,0,48,unused,r,world,20,Biome.VITRIAL_STEPPE,true,.7f,
                floor(t).toLong(),t-floor(t),animate,wet)
            check(batch.dropped==0 && batch.count<=210)
            var panoramas=0
            for(i in 0 until batch.count) if(batch.flags[i]==11) {
                panoramas++
                check(batch.floats[16*i+15]==1f && batch.floats[16*i+13] in 0f..1f)
            }
            check(panoramas in 1..2)
        }
        fun coverage(id:Int):Float {
            for(i in 0 until batch.count) if(batch.flags[i]==11 && batch.floats[16*i+6]==id.toFloat())
                return 1f-batch.floats[16*i+13]
            return 0f
        }

        // TRL1 is Cloudpine, RRT1 is Sunscar. A local tree or dropped grove
        // page cannot commandeer the whole skyline even during a fold.
        draw(0.0,desert)
        for(i in 1..90) {
            draw(i.toDouble(),if(i%19==0)desert else missing,i*.4,wide=i%7==0)
            check(coverage(5)==1f && coverage(3)==0f && sky.starts==0)
        }
        // Equivalent movement at three frame rates, then a reversal during a
        // fast horizontal pull. Fractional frames consume the same tick time.
        for(step in listOf(.5,1.0,2.0)) {
            draw(0.0,desert)
            var t=step
            while(t<=12.0) {
                draw(t,seam,t*.6)
                t+=step
            }
            check(abs(coverage(3)-.216f)<.001f && sky.starts==1)
            draw(13.0,otherSide,25.0)
            check(coverage(3) in 0.216f..0.26f && sky.starts==1)
            for(i in 14..28) draw(i.toDouble(),desert,25.0-(i-13)*.8)
            check(coverage(5)==1f && coverage(3)==0f && sky.starts==1)
        }
        // A long border run does not restart either layer. Check the
        // actual skyline coverage through repeated direction changes.
        for(i in 29..420) {
            draw(i.toDouble(),if(i%8<4)seam else otherSide,animate=false)
            if(i>55) check(coverage(3) in 0.46f..0.54f)
        }
        check(sky.starts==2)
        for(i in 421..468) draw(i.toDouble(),grove,wet=i>455)
        for(i in 469..501) draw(i.toDouble(),grove,wet=true)
        check(coverage(3)==1f && coverage(5)==0f)

        // Teleport, descent, world change (including same-seed reopen),
        // and a persistent missing page must all release the old sky.
        draw(502.0,desert,140.0)
        check(coverage(5)==1f && sky.starts==0)
        draw(503.0,road(11),140.0,34.0)
        check(coverage(11)==1f && sky.starts==0)
        draw(504.0,desert,140.0,34.0,world=99)
        check(coverage(5)==1f)
        draw(505.0,road(0,session=2),140.0,34.0,world=99)
        check(coverage(3)==1f)
        draw(506.0,desert)
        for(i in 507..580) draw(i.toDouble(),missing)
        check(coverage(3)==1f && sky.starts==1)
        // Keep four real Vulkan verge commands identical when only the
        // Hero's local ecology changes, including a compact fold and turn.
        draw(600.0,desert,6.0,20.0,world=100)
        val sample=IntArray(28)
        for(i in 0..3) {
            intArrayOf(2+i*3,20,0,intArrayOf(3,4,6,7)[i],8+i*8,0,0x56524731)
                .copyInto(sample,i*7)
        }
        val field=IntArray(16*12){if(it/16>=8)1 else 0}
        fun bank(local:Int,visible:Int=4):FloatArray {
            val roots=RootsPanel(1,IntArray(28),sample,IntArray(0),horizon=5)
            val path=WaterRoad(IntArray(28).apply {
                this[10]=local;this[16]=20;this[27]=0x54524c31
            },1,IntArray(28),roots)
            batch.clear()
            path.verge(batch,sky,360f,720f,6.0,20.0,28f,0,12,16,12,field,100,600)
            check(batch.count in visible..10 && batch.dropped==0)
            val first=(batch.count-visible)*16
            // Both solid cypress silhouettes retain full opacity.
            check(batch.floats[first+11]==1f && batch.floats[first+27]==1f)
            return batch.floats.copyOf(batch.count*16)
        }
        val still=bank(5)
        for(local in 1..8)check(still.contentEquals(bank(local)))
        field[2*16+2]=3 // six blocks of clearance under a bridge
        check(still.contentEquals(bank(5)))
        sample[26]=103
        check(!still.contentEquals(bank(5)))
        field[8*16+11]=0 // excavating a sprig never moves it to the floor below
        check(bank(5,3).size==still.size-16)
        check(sky.mistTint(20.0)==0x4cfbb07d)
        draw(601.0,seam,6.0,20.0,world=100,wide=true)
        val tint=sky.mistTint(20.0)
        check((tint and 255) in 126..129)
        check(sky.mistTint(24.0) ushr 24==0)
        println("NIGHT_SKY_PASS RRT1 gaps, Sunscar/Cloudpine reversals, grapples, descent, fold, world reset and two-layer bounds")
    }
}
