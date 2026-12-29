// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object BelfryChecks {
    fun verify() {
        fun sample(x:Int=42,y:Int=13,depth:Int=4)=IntArray(28).apply {
            intArrayOf(0x42464c31,x,y,y+depth,x-2,x+2,y-1,20,1,0,0,0,0).copyInto(this,15)
        }
        val p=sample()
        val pair=checkNotNull(Belfry.read(p))
        check(pair.x==42 && pair.lip==13 && pair.floor==17 && pair.ready)
        check(Belfry.read(p.copyOf(27))==null && Belfry.read(p.copyOf(29))==null)
        for(k in 15..27)for(v in intArrayOf(Int.MIN_VALUE,Int.MAX_VALUE)) {
            check(Belfry.read(p.copyOf().also { it[k]=v })==null)
        }
        for(i in intArrayOf(15,16,17,19,20,21,24,25,26,27)) {
            check(Belfry.read(p.copyOf().also { it[i]++ })==null)
        }
        check(Belfry.read(sample(depth=2))==null && Belfry.read(sample(depth=5))==null)
        check(Belfry.read(sample(-65534,-4094,3))!=null && Belfry.read(sample(65533,4091))!=null)
        check(Belfry.read(sample(-65535))==null && Belfry.read(sample(65534))==null)
        for(t in intArrayOf(-1,240))check(Belfry.read(p.copyOf().also { it[22]=t })==null)
        for(r in intArrayOf(-1,2))check(Belfry.read(p.copyOf().also { it[23]=r })==null)
        val waiting=checkNotNull(Belfry.read(p.copyOf().also { it[23]=0 }))
        check(!waiting.ready && waiting.hint!=pair.hint)

        check(Belfry.LIMIT<=60)
        val b=LumenQuadBatch(Belfry.LIMIT)
        fun denied(batch:LumenQuadBatch=b,mx:Float=256f,my:Float=192f,
                   cx:Double=42.5,cy:Double=13.0,u:Float=32f) {
            check(!pair.draw(batch,mx,my,cx,cy,u,true))
            check(batch.count==0 && batch.attempted==0 && batch.dropped==0)
        }
        denied(LumenQuadBatch(Belfry.LIMIT-1))
        denied(LumenQuadBatch(Belfry.LIMIT,1))
        b.holdForLater(1)
        denied()
        b.clear()
        b.artReady=false
        denied()
        b.artReady=true
        denied(mx=0f)
        denied(my=Float.NaN)
        denied(mx=Float.MAX_VALUE)
        denied(my=Float.MAX_VALUE)
        denied(cx=Double.NaN)
        denied(cy=Double.POSITIVE_INFINITY)
        denied(u=0f)
        denied(u=2049f)
        denied(cx=200.0)
        denied(cy=200.0)

        // Project the complete rectangle of each bat and marker. Even
        // transparent borders must clear the solid rim and both lamps.
        for(depth in 3..4)for(ready in 0..1) {
            val a=sample(-24,-17,depth).also { it[23]=ready }
            var still:FloatArray?=null
            val frames=mutableSetOf<Pair<Float,Float>>()
            for(t in 0..239) {
                a[22]=t
                val scene=checkNotNull(Belfry.read(a))
                check(scene.phase==t)
                for(motion in listOf(true,false)) {
                    b.clear()
                    check(scene.draw(b,256f,192f,-23.5,-17.0,32f,motion))
                    check(b.count==Belfry.LIMIT && b.dropped==0)
                    val f=b.floats
                    var bats=0
                    for(i in 0 until b.count) {
                        val k=i*16
                        val l=f[k]-256
                        val r=f[k+2]-256
                        val top=f[k+1]-192
                        val bottom=f[k+3]-192
                        check(l<r && top<bottom && top>= -64 && bottom<=32*depth)
                        val edge=when {
                            top>=32f -> 80f
                            bottom<=0f -> 48f
                            else -> 16f
                        }
                        check(l>= -edge && r<=edge) { "Belfry $depth / $t crosses stone at quad $i" }
                        if(b.flags[i]==LumenQuadBatch.TEX_SCENE) {
                            check(top>=32f && (if(bats==0)r<0 else l>0))
                            check((f[k+4]>f[k+6])==(bats==1))
                            if(motion)frames.add(minOf(f[k+4],f[k+6]) to f[k+5])
                            bats++
                        } else check(b.flags[i]==LumenQuadBatch.TEX_SOLID)
                    }
                    check(bats==2)
                    if(!motion) {
                        if(still==null)still=f.copyOf() else check(still.contentEquals(f))
                    }
                }
            }
            check(frames.size==8)
        }
    }
}
