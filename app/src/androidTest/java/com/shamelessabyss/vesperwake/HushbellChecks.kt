// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object HushbellChecks {
    fun verify() {
        val n=Hushbell.LIMIT
        check(n<=72)
        val b=LumenQuadBatch(n+4,4)
        val water=checkNotNull(Fordlight.read(IntArray(28).apply {
            this[0]=0x464f5231;this[3]=750;this[4]=750;this[5]=750;this[6]=1
        }))
        fun staff(mark:Int=1774,id:Int=28,life:Int=70,guard:Int=0,mounted:Boolean=false,
                  hooked:Boolean=false,low:Boolean=false,wet:Boolean=false,dy:Int=0,word:Int=0)=
            RootsPanel(0,IntArray(28).apply {this[7]=life},IntArray(0),IntArray(0),
                worn=1 shl(id-1),castX=mark,castY=dy,castWord=word,guarding=guard,riding=mounted,
                hooked=hooked,crouched=low,ford=if(wet)water else null)
        fun deny(kit:RootsPanel?=staff(),ticks:Int=14,target:LumenQuadBatch=b,
                 x:Float=128f,y:Float=96f,u:Float=32f) {
            for(reduced in listOf(false,true))
                check(!Hushbell.draw(target,kit,ticks,x,y,u,reduced) &&
                    target.attempted==0 && target.dropped==0)
        }
        deny(target=LumenQuadBatch(n-1))
        deny(target=LumenQuadBatch(n,1))
        deny(kit=staff(1734),target=LumenQuadBatch(n/2-1))
        b.holdForLater(1)
        deny()
        b.clear()
        b.artReady=false
        deny()
        b.artReady=true
        deny(x=Float.MAX_VALUE)
        deny(y=Float.NEGATIVE_INFINITY)
        deny(x=Float.NaN)
        deny(u=Float.NaN)
        deny(u=0f)
        deny(u=2049f)
        for(bad in listOf(null,staff(id=27),staff(life=0),staff(life=-1),staff(guard=1),
            staff(mounted=true),staff(hooked=true),staff(low=true),staff(wet=true),
            staff(dy=1),staff(word=1))) {
            check(Hushbell.mask(bad,14)==0)
            deny(bad)
        }
        for(word in intArrayOf(Int.MIN_VALUE,Int.MAX_VALUE,0,-1774,-1741,-1722,1611,1301))
            deny(staff(word))
        for(word in 1699..1801) for(t in 0..15) {
            val sides=when(word) {
                in 1721..1734 -> 1
                in 1741..1754 -> 2
                in 1761..1774 -> 3
                else -> 0
            }
            val kit=staff(word)
            val expected=if(t==word%20)sides else 0
            check(Hushbell.mask(kit,t)==expected)
            if(expected==0)deny(kit,t)
        }
        val west=LumenQuadBatch(n/2)
        val east=LumenQuadBatch(n/2)
        for(reduced in listOf(false,true)) {
            var still:FloatArray?=null
            val hashes=mutableSetOf<Int>()
            for(t in 14 downTo 1) {
                fun draw(target:LumenQuadBatch,side:Int) {
                    target.clear()
                    val kit=staff(1700+20*side+t)
                    check(Hushbell.draw(target,kit,t,128f,96f,32f,reduced))
                    check(target.count>0 && target.attempted==target.count && target.dropped==0)
                    for(i in 0 until target.count)check(target.flags[i]==LumenQuadBatch.TEX_SOLID)
                }
                draw(west,1)
                draw(east,2)
                draw(b,3)
                check(b.count==2*east.count && east.count==west.count && b.count<=n)
                val size=east.count*16
                for(i in 0 until east.count) {
                    val k=16*i
                    val f=east.floats
                    val g=west.floats
                    check(f[k]>=128+36 && f[k+2]<=128+96 && f[k]<f[k+2])
                    check(f[k+1]>=96-36 && f[k+3]<=96+20 && f[k+1]<f[k+3])
                    check(f[k]+g[k+2]==256f && f[k+2]+g[k]==256f)
                    for(j in k until k+16) {
                        if(j!=k && j!=k+2)check(f[j]==g[j])
                        check(b.floats[j]==g[j] && b.floats[j+size]==f[j])
                    }
                }
                val commands=b.floats.copyOf(2*size)
                if(reduced) {
                    if(still==null)still=commands else check(still.contentEquals(commands))
                } else check(hashes.add(commands.contentHashCode()))
            }
        }
    }
}
