// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** Verify the emitted Vulkan commands independently of the VLT1 reader. */
internal object DrystoneChecks {
    private const val MX=512f
    private const val MY=384f
    private const val HUD=320

    @JvmStatic fun main(args:Array<String>)=verify()

    private fun Drystone.emit(batch:LumenQuadBatch,unit:Float=32f,tick:Long=0,
                               animate:Boolean=true,dx:Double=0.0,dy:Double=0.0) {
        draw(batch,x+.5-dx,y.toDouble()-dy,MX,MY,unit,tick,animate)
    }

    private fun validate(batch:LumenQuadBatch,stage:Int,u:Float,limit:Int) {
        check(batch.count in 1..limit && batch.attempted==batch.count && batch.dropped==0)
        val low=if(stage==1 || stage==9)MY else MY+u
        val high=when(stage) { 9 -> MY-2*u; 2,3 -> MY; else -> MY-u }
        val f=batch.floats
        var above=false
        var below=false
        for(i in 0 until batch.count) {
            val j=i*16
            check(f[j]>=MX-u/2-.001f && f[j+2]<=MX+u/2+.001f && f[j]<f[j+2])
            check(f[j+1]>=high-.001f && f[j+3]<=low+.001f && f[j+1]<f[j+3])
            check(batch.flags[i]==0 || batch.flags[i]==LumenQuadBatch.FX_EMISSIVE_GLOW)
            for(k in 8..15)check(f[j+k] in 0f..1f)
            above=above || f[j+3]<=MY-.5f*u
            below=below || f[j+1]>=MY+.5f*u
            if(stage==9 && f[j+3]>MY-23*u/16+.001f) {
                check(f[j+2]<=MX-5*u/16+.001f || f[j]>=MX+5*u/16-.001f)
            }
            if(stage in 4..8 && f[j+1]<MY+u*.25f && f[j+3]>MY-u*.125f) {
                // The Surveyor can stand between the crest and coffer.
                // Only single-pixel chains or glints cross the centre band.
                check(f[j+2]-f[j]<=u/16+.001f)
            }
        }
        if(stage in 4..8)check(above && below)
        if(stage==9) {
            check(above)
            for(side in intArrayOf(-1,1))check((0 until batch.count).any {
                val x=MX+side*u*.4f
                f[it*16]<=x && f[it*16+2]>=x && abs(f[it*16+3]-MY)<.001f
            })
        }
    }

    // Sample the actual occupied pixels independently of guild colours,
    // bevels and glints. The three skylines must read at eight pixels wide.
    private fun silhouette(batch:LumenQuadBatch,u:Int):List<Int> {
        val f=batch.floats
        return List(2*u) { row ->
            val y=MY-row-.5f
            var mask=0
            for(col in 0 until u) {
                val x=MX-u/2+col+.5f
                if((0 until batch.count).any {
                    val j=it*16
                    x>=f[j] && x<f[j+2] && y>=f[j+1] && y<f[j+3]
                })mask=mask or (1 shl col)
            }
            mask
        }
    }

    private fun plumbline() {
        val signs=mutableSetOf<Int>()
        var peak=0
        for(family in 1..3)for(depth in 1..25) {
            val mark=Drystone(-9,19,family,1,depth)
            val still=LumenQuadBatch(Drystone.LIMIT)
            mark.emit(still,tick=Long.MIN_VALUE,animate=false)
            val again=LumenQuadBatch(Drystone.LIMIT)
            mark.emit(again,tick=Long.MAX_VALUE,animate=false)
            check(still.floats.contentEquals(again.floats) && still.flags.all { it==0 })
            check(signs.add(still.floats.contentHashCode()))
            for(limit in listOf(Drystone.SIMPLE,Drystone.LIMIT)) {
                val batch=LumenQuadBatch(limit+HUD,HUD)
                for(unit in listOf(8f,13.5f,14f,31.875f,80f))for(step in 0..15) {
                    batch.clear()
                    mark.emit(batch,unit,step*7L)
                    validate(batch,1,unit,if(unit<14f)Drystone.SIMPLE else limit)
                    peak=maxOf(peak,batch.count)
                }
            }
            val tight=LumenQuadBatch(Drystone.SIMPLE-1)
            mark.emit(tight)
            check(tight.count==0 && tight.dropped==0)
        }
        println("PLUMBLINE_PAINT_PASS 75 depth marks, 12000 frames, peak $peak/64")
    }

    fun verify() {
        plumbline()
        val detailed=LumenQuadBatch(Drystone.LIMIT+HUD,HUD)
        val compact=LumenQuadBatch(Drystone.SIMPLE+HUD,HUD)
        val largeSet=mutableSetOf<Int>()
        val smallSet=mutableSetOf<Int>()
        var frames=0
        for(family in 1..3)for(stage in 1..9) {
            // Tiny Continental seed 101: surface cairn at 25,-5, seals at
            // 25,14 and 25,15. No changes to the world are made here.
            val y=when(stage) { 1,9 -> -5; 2 -> 14; else -> 15 }
            val site=Drystone(25,y,family,stage)
            val first=LumenQuadBatch(Drystone.LIMIT)
            val second=LumenQuadBatch(Drystone.LIMIT)
            site.emit(first,tick=Long.MIN_VALUE,animate=false)
            site.emit(second,tick=Long.MAX_VALUE,animate=false)
            check(first.flags.all { it==0 } && first.floats.contentEquals(second.floats))
            check(largeSet.add(first.floats.contentHashCode()))
            compact.clear()
            site.emit(compact,animate=false)
            check(smallSet.add(compact.floats.contentHashCode()))
            second.clear()
            site.emit(second,animate=false,dx=.25,dy=-.125)
            check(first.count==second.count)
            for(k in 0 until first.count*16) {
                val shift=when(k%16) {0,2->8f; 1,3->-4f; else->0f}
                check(abs(second.floats[k]-first.floats[k]-shift)<.001f)
            }
            val motion=mutableSetOf<Int>()
            for(u in floatArrayOf(8f,12.5f,14f,32f,49.75f))for(i in 0..15) {
                detailed.clear()
                compact.clear()
                site.emit(detailed,u,i*7L)
                site.emit(compact,u,i*7L)
                validate(detailed,stage,u,if(u<14f)Drystone.SIMPLE else Drystone.LIMIT)
                validate(compact,stage,u,Drystone.SIMPLE)
                if(u==32f)motion.add(detailed.floats.contentHashCode())
                frames+=2
            }
            check(motion.size>1) { "Static glyph for family $family stage $stage" }
            val tight=LumenQuadBatch(Drystone.SIMPLE+HUD,HUD)
            tight.rect(0f,0f,1f,1f,-1)
            site.emit(tight)
            check(tight.attempted==1 && tight.count==1 && tight.dropped==0)
            val crowded=LumenQuadBatch(Drystone.LIMIT+HUD,HUD)
            crowded.rect(0f,0f,1f,1f,-1)
            site.emit(crowded)
            check(crowded.count in 2..Drystone.SIMPLE+1)
            repeat(HUD) { crowded.rect(0f,0f,1f,1f,-1,LumenQuadBatch.FLAG_CRITICAL) }
            check(crowded.dropped==0)
        }
        for(u in listOf(8,16))for(cap in listOf(Drystone.SIMPLE,Drystone.LIMIT)) {
            val shapes=mutableSetOf<List<Int>>()
            for(guild in 1..3) {
                val batch=LumenQuadBatch(cap)
                val mouth=Drystone(-41,-21,guild,9)
                mouth.emit(batch,u.toFloat(),animate=false)
                val mask=silhouette(batch,u)
                check(shapes.add(mask)) { "shared guild outline at unit $u budget $cap" }
                check(mask.first()!=0 && mask.last()!=0)
                batch.clear()
                mouth.emit(batch,u.toFloat(),tick=35)
                check(silhouette(batch,u)==mask)
            }
        }
        detailed.clear()
        val anchor=Drystone(-1_000_192,10,2,4)
        for(away in doubleArrayOf(-200.0,200.0,Double.NaN,Double.NEGATIVE_INFINITY)) {
            anchor.emit(detailed,dx=away)
            anchor.emit(detailed,dy=away)
        }
        for(u in floatArrayOf(-1f,0f,Float.NaN,Float.POSITIVE_INFINITY))anchor.emit(detailed,u)
        for(invalid in intArrayOf(-1,0,4,9,Int.MAX_VALUE))Drystone(0,0,invalid,1).emit(detailed)
        for(invalid in intArrayOf(-1,0,10,Int.MAX_VALUE))Drystone(0,0,1,invalid).emit(detailed)
        check(detailed.attempted==0)
        val mouth=Drystone(-41,-21,3,9)
        mouth.emit(detailed,dy=-12.0)
        mouth.emit(detailed,dy=14.0)
        check(detailed.attempted==0)
        mouth.emit(detailed,dy=13.75)
        check(detailed.count>0)
        detailed.clear()
        // Compare the actual DeckPaint contact plane through fractional pan
        // and zoom. Both terminal bindings sit below the returning posts.
        val plank=LumenQuadBatch(5)
        for(u in floatArrayOf(8f,17.375f,32f)) {
            plank.clear()
            val cx=mouth.x+.3125
            val cy=mouth.y-.4375
            DeckPaint().paint(plank,intArrayOf(23),null,mouth.x,mouth.y,intArrayOf(0),
                1,1,mouth.x,mouth.y,MX,MY,cx,cy,u)
            check(plank.count==5)
            val contact=plank.floats[1]
            for(family in 1..3) {
                detailed.clear()
                Drystone(mouth.x,mouth.y,family,9).draw(detailed,cx,cy,MX,MY,u,0,false)
                check((0 until detailed.count).maxOf { detailed.floats[it*16+3] }==contact)
            }
        }
        detailed.clear()
        anchor.emit(detailed,dx=16.4)
        check(detailed.count>0)
        detailed.clear()
        anchor.emit(detailed,dy=12.8)
        check(detailed.count>0)
        println("DRYSTONE_PASS $frames frames, 27 distinct sites, peaks ${detailed.peak}/${compact.peak}, " +
            "cell containment, culling, reduced motion and $HUD HUD quads")
    }
}
