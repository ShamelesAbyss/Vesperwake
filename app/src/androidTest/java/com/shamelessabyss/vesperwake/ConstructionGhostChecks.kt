// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object ConstructionGhostChecks {
    fun verify() {
        for(dir in listOf(-1,1)) for(ready in listOf(true,false)) for(size in listOf(8f,24f,51.5f,256f)) {
            val b=LumenQuadBatch(22,4)
            val width=(3*size+1).toInt()
            val bottom=(2*size+1).toInt()
            fun step(x:Float=size,y:Float=size,u:Float=size,d:Int=dir,w:Int=width,h:Int=bottom)=
                ConstructionGhost.step(b,x,y,u,d,w,h,ready)
            check(!step(y=size-.25f) && !step(h=bottom-2) && !step(d=0) && !step(u=7f))
            check(!step(x=Float.NaN) && !step(y=Float.POSITIVE_INFINITY) && !step(u=Float.NaN))
            check(!step(x=if(dir<0)size-.5f else size+2f))
            b.holdForLater(1)
            check(!step() && b.count==0 && b.attempted==0)
            b.holdForLater(0)
            check(step() && b.count==18 && !step() && b.dropped==0 && b.attempted==18)
            for(i in 0 until b.count) {
                val x=if(i<6)size else size*(1+dir)
                val y=if(i<12)size else 0f
                val o=i*16
                val a=b.floats
                check(a[o]>=x && a[o+1]>=y && a[o+2]<=x+size && a[o+3]<=y+size)
                check(a[o]<a[o+2] && a[o+1]<a[o+3])
                if(i%6==5)check((a[o+1]<y+.4f*size)==ready)
            }
            b.clear()
            b.holdForLater(7)
            fun camp(x:Float)=ConstructionGhost.camp(b,x,0f,size,width,bottom,ready)
            check(!camp(0f))
            b.holdForLater(6)
            check(!camp(-1f) && !camp(size+2f) && b.attempted==0)
            check(camp(0f) && b.count==12 && b.dropped==0)
        }
    }
}
