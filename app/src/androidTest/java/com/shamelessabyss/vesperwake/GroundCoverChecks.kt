// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.RainWindow
import com.shamelessabyss.vesperwake.core.Sandbox

internal object GroundCoverChecks {
    fun verify() {
        val sheet=ByteArray(TrailSheet.WIDTH*TrailSheet.HEIGHT*4)
        val corner=((GroundCover.Y+51)*TrailSheet.WIDTH+GroundCover.endX-1)*4
        sheet[corner]=1
        check(!GroundCover.install(sheet) && sheet.count { it!=0.toByte() }==1)
        sheet[corner]=0
        check(GroundCover.install(sheet))
        fun pixel(x:Int,y:Int)=sheet[(y*TrailSheet.WIDTH+x)*4+3]!=0.toByte()
        for(y in GroundCover.Y until GroundCover.Y+52)for(x in GroundCover.X until GroundCover.endX) {
            val dx=(x-GroundCover.X)%GroundCover.DX
            val dy=(y-GroundCover.Y)%GroundCover.DY
            if(dx !in 2..27 || dy !in 2..23)check(!pixel(x,y))
            if(dy==23) {
                val first=x-(x-GroundCover.X)/GroundCover.DX%5*GroundCover.DX
                check(pixel(first,y)==pixel(x,y))
            }
        }
        val field=IntArray(16*12){if(it/16>=8)1 else 0}
        val sample=IntArray(28)
        intArrayOf(5,20,0,2,128,0,0x56524731).copyInto(sample)
        val path=WaterRoad(IntArray(28).apply { this[10]=5;this[16]=20;this[27]=0x54524c31 },
            1,IntArray(28),RootsPanel(1,IntArray(28),sample,IntArray(0)))
        val batch=LumenQuadBatch(1)
        val sky=SkyTransit()
        val weather=RainWindow.sample(Sandbox.begin(0),-390,16)
        check(weather.raining(5)!=weather.raining(6))
        val wet=if(weather.raining(5))5 else 6
        fun draw(tick:Long=0,px:Double=10.0,day:Float=1f,rain:Boolean=false,
                 camera:Double=6.0,seed:Long=100,root:Int=wet):FloatArray {
            batch.clear()
            sample[0]=root-390
            path.verge(batch,sky,360f,720f,camera-390,20.0,28f,-390,12,16,12,field,seed,tick,0,
                day,if(rain)weather else null,px-390,19.28)
            check(batch.dropped==0 && batch.count<=1)
            check(batch.groundCoverCuts==if(batch.count>0 && batch.flags[0]==LumenQuadBatch.TEX_SURVEYOR)1 else 0)
            return batch.floats.copyOf(batch.count*16)
        }
        val still=draw()
        check(still.size==16 && batch.flags[0]==LumenQuadBatch.TEX_SURVEYOR)
        check(still.contentEquals(draw(px=wet+.5)))
        check(draw(day=0f)[8]<still[8] && draw(rain=true)[9]<still[9])
        check(draw(rain=true,root=11-wet)[9]==still[9])
        check((0L..15L).map { draw(seed=it*32)[5] }.distinct().size==2)
        val pan=draw(camera=7.0)
        check(pan[0]==still[0]-28f && pan[2]==still[2]-28f && (3..15).all { pan[it]==still[it] })
        val bends=(1L..201L step 4).map { draw(it,rain=true) }
        check(bends.map { it[4] }.distinct().size==5)
        check(bends.all { it[0]==still[0] && it[2]==still[2] && it[3]==still[3] })
        val wind=draw(10)
        batch.clear()
        path.verge(batch,sky,360f,720f,-384.0,20.0,28f,-390,12,16,12,field,100,10,0,1f)
        check(batch.count==1 && wind.contentEquals(batch.floats))
        val folded=draw(10,wet+.5)
        check(folded[1]>still[1] && folded[3]==still[3])
        val habitats=mutableSetOf<Float>()
        field[5*16+wet]=1 // A low lintel keeps cypress out while two rows are open.
        for(climate in listOf(1,2,3,4,5,7,8)) {
            sample[3]=climate
            check(habitats.add(draw()[4]) && batch.flags[0]==LumenQuadBatch.TEX_SURVEYOR)
        }
        field[5*16+wet]=0
        for(climate in listOf(3,4,6)) {
            sample[3]=climate
            check(draw().contentEquals(draw(day=-1f)) && batch.flags[0]==LumenQuadBatch.TEX_SCENE)
        }
        sample[3]=1
        sample[5]=103
        check(draw().contentEquals(draw(day=-1f)) && batch.flags[0]==LumenQuadBatch.TEX_SCENE)
        sample[5]=0
        field[7*16+wet]=1
        check(draw().isEmpty())
        field[7*16+wet]=0
        field[8*16+wet]=0
        check(draw().isEmpty())
        println("GROUND_COVER_PASS habitats=7 bends=5 quads=1 rooted reduced sprigs")
    }
}
