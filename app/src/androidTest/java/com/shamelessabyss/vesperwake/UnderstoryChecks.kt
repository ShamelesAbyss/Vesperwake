// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object UnderstoryChecks {
    fun verify() {
        ThimblewickChecks.verify()
        fun sample()=IntArray(28).apply {
            intArrayOf(0x554e4431,42,17,1,3,1,36,0,0,0,0,0,0).copyInto(this,15)
        }
        val page=sample()
        val room=checkNotNull(Understory.read(page))
        check(room.x==42 && room.floor==17 && room.dir==1 && room.depth==3 && room.lit)
        check(Understory.read(page.copyOf(27))==null && Understory.read(page.copyOf(29))==null)
        fun reject(key:Int,value:Int)=check(Understory.read(page.copyOf().also { it[key]=value })==null)
        for(i in 15..27)for(v in intArrayOf(Int.MIN_VALUE,Int.MAX_VALUE))reject(i,v)
        for(i in 23..27)reject(i,1)
        reject(15,0)
        reject(16,65534)
        reject(17,-4093)
        reject(18,0)
        reject(19,2)
        reject(19,6)
        reject(20,-1)
        reject(20,4)
        reject(21,-1)
        reject(21,240)
        reject(22,-1)
        reject(22,4)
        check(Understory.read(sample().apply { this[16]=65533;this[17]=4095 })!=null)
        check(Understory.read(sample().apply { this[16]=-65534;this[17]=-4092;this[18]=-1 })!=null)
        check(Understory.read(sample().apply { this[16]=-65535;this[18]=-1 })==null)

        check(room.sibling==null)
        val paired=sample().apply { this[23]=0x44495031;this[25]=2 }
        fun invalid(key:Int,value:Int)=check(Understory.read(paired.copyOf().also { it[key]=value })==null)
        invalid(16,-65535)
        invalid(23,0)
        invalid(24,-1)
        invalid(24,4)
        invalid(25,3)
        invalid(26,1)
        invalid(27,1)
        val pair=checkNotNull(Understory.read(paired))
        val other=checkNotNull(pair.sibling)
        check(other.dir== -1 && other.stage==0 && other.variant==2 && other.sibling==null)
        val n=Understory.LIMIT
        val stream=LumenQuadBatch(n*2)
        val solo=LumenQuadBatch(n)
        val still=checkNotNull(Understory.read(sample().apply {
            this[18]=-1; this[20]=0; this[22]=2
        }))
        for(motion in listOf(false,true)) {
            stream.clear()
            solo.clear()
            check(pair.drawPair(stream,256f,192f,42.5,17.0,32f,motion))
            check(still.drawPair(solo,256f,192f,42.5,17.0,32f,motion))
            check(stream.count in solo.count+1..2*n && stream.dropped==0)
            val start=(stream.count-solo.count)*16
            for(i in 0 until solo.count*16)check(stream.floats[start+i]==solo.floats[i])
        }
        // With only one allocation available the active seam stays legible.
        solo.clear()
        check(pair.drawPair(solo,256f,192f,42.5,17.0,32f,true))
        check(solo.count>0 && solo.dropped==0)
        for(j in 0 until solo.count*16 step 16)check(solo.floats[j]>=272)
        // Looking at just the left wall does not cull it with the right wall.
        solo.clear()
        check(!pair.drawPair(solo,16f,192f,40.5,17.0,32f,true))
        check(solo.count>0 && solo.dropped==0)
        check(n<=110)
        val b=LumenQuadBatch(n)
        fun deny(target:LumenQuadBatch=b,mx:Float=256f,my:Float=192f,cx:Double=42.5,cy:Double=17.0,u:Float=32f) {
            check(!room.draw(target,mx,my,cx,cy,u,true) && target.attempted==0)
        }
        deny(LumenQuadBatch(n-1))
        deny(LumenQuadBatch(n,1))
        b.holdForLater(1)
        deny()
        b.clear()
        b.artReady=false
        deny()
        b.artReady=true
        deny(mx=0f)
        deny(my=Float.MAX_VALUE)
        deny(mx=Float.MAX_VALUE)
        deny(u=0f)
        deny(u=2049f)
        deny(cy=Double.NaN)
        deny(cx=Double.POSITIVE_INFINITY)
        deny(cx= -100.0)
        deny(cy= -100.0)
        deny(cx=100.0)
        deny(cy=100.0)

        val mirrored=LumenQuadBatch(n)
        val stages=mutableSetOf<Int>()
        for(depth in 3..5)for(stage in 0..3) {
            val variants=mutableSetOf<Int>()
            for(variant in 0..3) {
                val p=sample().apply {
                    this[16]=-21
                    this[17]=-11
                    this[19]=depth
                    this[20]=stage
                    this[22]=variant
                }
                var still:FloatArray?=null
                val live=mutableSetOf<Int>()
                for(t in 0..239) {
                    p[21]=t
                    p[18]=1
                    val east=checkNotNull(Understory.read(p))
                    p[18]=-1
                    val west=checkNotNull(Understory.read(p))
                    check(east.phase==t && east.variant==variant && east.stage==stage &&
                        west.stage==stage && east.lit==(stage in 1..2) && east.lit==west.lit)
                    fun paint(scene:Understory,batch:LumenQuadBatch,motion:Boolean) {
                        batch.clear()
                        check(scene.draw(batch,256f,192f,-20.5,-11.0,32f,motion))
                        check(batch.count in 1..n && batch.dropped==0)
                    }
                    paint(east,b,true)
                    paint(west,mirrored,true)
                    check(b.count==mirrored.count)
                    val f=b.floats
                    val m=mirrored.floats
                    for(i in 0 until b.count) {
                        val j=i*16
                        check(b.flags[i]==LumenQuadBatch.TEX_SOLID && mirrored.flags[i]==b.flags[i])
                        check(f[j]+m[j+2]==512f && f[j+2]+m[j]==512f)
                        for(a in 1..15)if(a!=2)check(f[j+a]==m[j+a])
                        check(f[j]>=272 && f[j+2]<=336 && f[j]<f[j+2])
                        check(f[j+1]>=192-depth*32 && f[j+3]<=192 && f[j+1]<f[j+3])
                        // In a shallow cave the upper tile of the inner column
                        // belongs to the hanging lights, including all spores.
                        if(depth==3 && f[j+1]<152)check(f[j]>=304)
                        if(east.lit)check(f[j+2]<=304 || f[j+3]<=160) { "Lumen covered at $stage / $depth / $variant / $t / $i" }
                    }
                    var key=1
                    for(j in 0 until b.count*16)key=31*key+f[j].toRawBits()
                    live.add(key)
                    paint(east,b,false)
                    if(still==null) {
                        still=f.copyOf(b.count*16)
                        check(variants.add(still.contentHashCode()))
                        check(stages.add(still.contentHashCode()))
                    } else {
                        check(still.size==b.count*16)
                        for(j in still.indices)check(still[j]==f[j])
                    }
                }
                check(live.size>=80)
            }
        }
    }
}
