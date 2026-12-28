// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object CindercombChecks {
    fun verify() {
        fun page(stage:Int=1,dir:Int=1,tick:Int=0)=IntArray(28).apply {
            this[0]=0x43484e31; this[7]=tick
            this[10]=0x434d4231; this[11]=if(dir==1)47 else -48
            this[12]=if(dir==1)16 else -17
            this[13]=dir; this[14]=stage
        }
        check(Cindercomb.read(page().copyOf(27))==null && Cindercomb.read(page().copyOf(29))==null)
        for((at,v) in listOf(0 to 0x53494c31,7 to -1,7 to 240,10 to 0,11 to -65537,11 to 65536,
            12 to -4097,12 to 4096,13 to 0,13 to 2,14 to 0,14 to 5))
            check(Cindercomb.read(page().apply { this[at]=v })==null)

        val exact=LumenQuadBatch(31,7)
        val tight=LumenQuadBatch(30,7)
        val west=LumenQuadBatch(24)
        val ref=LumenQuadBatch(24)
        val still=LumenQuadBatch(24)
        val marks=mutableSetOf<Int>()
        for(stage in 1..4) {
            for(tick in 0..239) {
                val words=page(stage,1,tick)
                val a=checkNotNull(Cindercomb.read(words))
                words.fill(0)
                val z=checkNotNull(Cindercomb.read(page(stage,-1,tick)))
                check(a.stage==stage && a.side==1 && a.x==47 && a.y==16 && z.side== -1)
                fun draw(b:LumenQuadBatch,c:Cindercomb,animate:Boolean) {
                    b.clear()
                    c.draw(b,160f,96f,c.x+.5-2*c.side,c.y+.5,32f,animate)
                    check(b.attempted==b.count && b.dropped==0 && b.criticalDrops==0)
                }
                draw(exact,a,true)
                draw(west,z,true)
                draw(tight,a,true)
                draw(still,a,false)
                if(tick==0) {
                    draw(ref,a,false)
                    check(marks.add(ref.floats.contentHashCode()))
                }
                check(exact.count==24 && west.count==24 && tight.count==0)
                check(still.count==24 && still.floats.contentEquals(ref.floats))
                if(tick==24)check(!exact.floats.contentEquals(still.floats))
                for(i in 0 until exact.count) {
                    val k=i*16
                    val f=exact.floats
                    val g=west.floats
                    check(f[k]<f[k+2] && f[k+1]<f[k+3])
                    check(f[k]>=176f && f[k+2]<=240f && f[k+1]>=48f && f[k+3]<=116f)
                    check(f[k]+g[k+2]==320f && f[k+2]+g[k]==320f)
                    check(f[k+1]==g[k+1] && f[k+3]==g[k+3])
                    for(j in 8..15)check(f[k+j]==g[k+j])
                    // No drawing across the lamp or placement centre.
                    if(stage>=2)check(f[k+2]<=218f || f[k]>=230f || f[k+3]<=90f || f[k+1]>=102f)
                }
            }
        }
        val a=checkNotNull(Cindercomb.read(page(4)))
        for(cx in listOf(47.5,46.5,48.5,47.0))for(cy in listOf(16.0,16.5,17.0)) {
            exact.clear()
            a.draw(exact,16f,16f,cx,cy,32f,true)
            for(i in 0 until exact.count)for(j in 0..3)check(exact.floats[16*i+j] in 0f..32f)
        }
        exact.clear()
        for(cx in listOf(Double.NaN,Double.POSITIVE_INFINITY,-99.0,100.0))
            a.draw(exact,160f,96f,cx,16.5,32f,true)
        for(u in listOf(0f,-1f,2049f,Float.NaN))
            a.draw(exact,160f,96f,47.5,16.5,u,true)
        a.draw(exact,160f,0f,47.5,16.5,32f,true)
        a.draw(exact,160f,96f,47.5,Double.NaN,32f,true)
        check(exact.attempted==0)
    }
}
