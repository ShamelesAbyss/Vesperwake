// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.Biome
import kotlin.math.abs
import kotlin.math.floor

/** Inspect the actual Android-to-Vulkan panorama commands, including inverse opacity. */
internal object NightSkyChecks {
    private fun road(region:Int, neighbor:Int=0, share:Int=0, session:Long=1, local:Int=3, light:Int=0x264257):WaterRoad {
        val page=if(region==0)null else RootsPanel(1,IntArray(28),IntArray(0),IntArray(0),
            horizon=region,neighbor=neighbor,approach=share,sampledRegion=local,zenith=light)
        return WaterRoad(IntArray(28).apply {
            this[10]=local
            this[16]=20
            this[27]=0x54524c31
        },session,scenery=page)
    }

    private fun rootedCypress() {
        val b=LumenQuadBatch(2,1)
        val forms=HashSet<Pair<Int,Int>>()
        for(seed in longArrayOf(0L,51L,99L,Long.MIN_VALUE,Long.MAX_VALUE))for(col in -31..31) {
            fun draw(root:Float,ground:Float,u:Float):FloatArray {
                b.clear()
                Lanternfen.cypress(b,seed,col,root,ground,6*u,8*u,-1)
                check(b.count==1 && b.dropped==0 && b.floats[11]==1f && b.floats[15]==1f)
                check(!b.canFitScene(1))
                val f=b.floats
                val w=f[2]-f[0]
                val h=f[3]-f[1]
                check(w in 4.5f*u..6f*u && h in 6.6f*u..8f*u)
                val pivot=if(f[4]>f[6])51f/96f else 45f/96f
                check(abs(f[0]+pivot*w-root)<.001f && abs(f[3]-ground)<.001f)
                return f.copyOf(16)
            }
            val a=draw(314f,482f,22f)
            val folded=draw(103f,132f,11f)
            for(i in 4 until 16) check(a[i]==folded[i])
            check(abs((a[2]-a[0])-2*(folded[2]-folded[0]))<.001f)
            check(abs((a[3]-a[1])-2*(folded[3]-folded[1]))<.001f)
            check(a.contentEquals(draw(314f,482f,22f)))
            forms+=Pair((a[2]-a[0]).toInt(),(a[3]-a[1]).toInt())
        }
        check(forms.size>100)
    }

    fun verify() {
        rootedCypress()
        GroundCoverChecks.verify()
        val desert=road(5)
        val grove=road(3)
        val seam=road(5,3,48)
        val otherSide=road(3,5,48)
        val missing=road(0)
        val batch=LumenQuadBatch(256)
        val sky=SkyTransit()
        val unused=IntArray(0)
        fun draw(t:Double,r:WaterRoad,x:Double=0.0,y:Double=20.0,world:Long=7L,
                 wide:Boolean=false,wet:Boolean=false,animate:Boolean=true,sun:Float=.7f) {
            batch.clear()
            sky.draw(batch,if(wide)1700 else 720,if(wide)860 else 1420,28f,x,y,
                0,0,48,unused,r,world,20,Biome.VITRIAL_STEPPE,true,sun,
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
        // Rain and twilight during a contested seam cannot evict either
        // geographic slot. Both native commands carry the same regional
        // light, even on a falling edge or a fractional display callback.
        for(step in listOf(.5,1.0,2.0)) {
            draw(0.0,desert)
            var t=step
            var prior=0f
            while(t<=96.0) {
                val rain=t>24.0 && t<=60.0
                val sun=if(t.toInt()%2==0).359f else .361f
                draw(t,if(t.toInt()%2==0)seam else otherSide,
                    wide=t.toInt()%5==0,wet=rain,sun=sun)
                var count=0
                var amount=0f
                for(i in 0 until batch.count)if(batch.flags[i]==11) {
                    val j=i*16
                    check(batch.floats[j+14]==1f)
                    check(batch.floats[j+9]==38f/255f && batch.floats[j+10]==66f/255f &&
                        batch.floats[j+11]==87f/255f)
                    if(count++==0)amount=batch.floats[j+12]
                    else check(batch.floats[j+12]==amount)
                }
                check(count==2 && amount in 0f..1f && abs(amount-prior)<.064*step)
                check(sky.starts==1)
                if(t>24.0)check(coverage(3) in .46f.. .54f)
                if(t==54.0)check(amount==1f)
                if(t==96.0)check(amount==0f)
                prior=amount
                t+=step
            }
        }
        // A new six-tick RRT1 light observation can reverse before the
        // previous one finishes. Same-tick redraws do not spend a step.
        val dawn=road(5,light=0x9e4257)
        fun red():Int {
            val i=(0 until batch.count).first { batch.flags[it]==11 }
            return (batch.floats[i*16+9]*255+.5f).toInt()
        }
        draw(0.0,desert)
        draw(1.0,dawn)
        check(red()==58)
        draw(2.0,dawn)
        check(red()==78)
        draw(2.0,desert,wide=true)
        check(red()==78)
        draw(3.0,desert)
        check(red()==71)
        for(t in 4..8)draw(t.toDouble(),desert)
        check(red()==38)
        draw(9.0,dawn,world=83)
        check(red()==158)
        // The same mesa is a minority on both sides of a three-region seam.
        // Composite in draw order so a retained command hidden by a new,
        // opaque foreground does not count as visible.
        fun mesa():Double {
            var seen=0.0
            for(i in 0 until batch.count)if(batch.flags[i]==11) {
                val inverse=batch.floats[i*16+13].toDouble()
                seen=seen*inverse+if(batch.floats[i*16+6]==5f)1.0-inverse else 0.0
            }
            return seen
        }
        val pineEdge=road(3,5,46)
        val frostEdge=road(4,5,46)
        for(step in listOf(.5,1.0,2.0)) {
            var t=0.0
            var previous=0.0
            while(t<=200.0) {
                // Interrupt the return leg while both layers are still in use.
                val returning=t in 137.0..145.0
                draw(t,if(t<40.0 || returning)pineEdge else frostEdge,
                    x=if(t<=130)t*.25 else (260-t)*.25,wide=t.toInt()%3==0,wet=t>=30)
                val contribution=mesa()
                if(t>=40.0)check(contribution>.42 && kotlin.math.abs(contribution-previous)<.05*step)
                previous=contribution
                t+=step
            }
            check(sky.starts==2 && previous in .42.. .46 && coverage(4)>.5f)
            val pineFringe=road(3,5,2)
            val frostFringe=road(4,5,2)
            t=0.0
            while(t<=136.0) {
                draw(t,if(t<40.0)pineFringe else frostFringe)
                check(mesa()<.002)
                t+=step
            }
            check(coverage(4)>.99f && mesa()>0.0)
        }
        // Classic still sends its original private command.
        batch.clear()
        ClassicVista.steppe(batch,720,1420,28f,0.0,20.0,20,7L,.7f,0,true)
        val base=(batch.count-1)*16
        check(batch.flags[batch.count-1]==11 && batch.floats[base+5]==1f && batch.floats[base+14]==0f)
        println("NIGHT_SKY_PASS RRT1 gaps, Sunscar/Cloudpine reversals, grapples, descent, fold, world reset and two-layer bounds")
    }
}
