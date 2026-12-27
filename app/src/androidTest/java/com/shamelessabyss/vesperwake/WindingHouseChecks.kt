// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.LightField
import kotlin.math.floor

internal object WindingHouseChecks {
    fun verify() {
        // Local geometry of Tiny 142 at the second landing, before discovery.
        val page=intArrayOf(0x485a4e31,19,0,8231,211,6,301,6,0,0,0,0,384,8,
            0,0,0,0,0,0,0,0,1,17,1,1,2,(16384+52) shl 16)
        val trail=IntArray(28).apply { this[10]=10;this[27]=0x54524c31 }
        val wild=IntArray(28).apply { this[0]=0x574c4431 }
        val cells=IntArray(17*13)
        val field=ByteArray(cells.size*2)
        fun index(x:Int,h:Int)=(7-h)*17+8+x
        fun tile(x:Int,h:Int,id:Int,tag:Int=id) {
            cells[index(x,h)]=id
            field[index(x,h)]=tag.toByte()
        }
        for(x in -8..8)for(h in -5..7)
            if(h<=0 || x !in -3..3 || h>3 && x !in -2..2 || h>4 && x!=0)tile(x,h,3,35)
        val first=pitLight(293,45,cells,301.5,51.243)
        check(first.at(299,49)==0 && first.at(299,50)>0)
        fun read():HorizonMark=HorizonWindow().sample(1,1,301,1,page[24]){page.copyInto(it);true}.single{it.slot==1}
        val arrival=read()
        check(arrival.windingFloor==52 && !arrival.known)
        val b=LumenQuadBatch(544,64)
        val f=b.floats
        var seats=0
        var mint=false
        fun frame(m:HorizonMark=arrival,t:Long=0,tier:Int=8192,light:LightField?=first,
                  room:Int=480,x:Double=301.5,y:Double=51.243,dx:Float=0f):Int {
            b.clear()
            b.holdForLater(480-room)
            val road=WaterRoad(trail,1,wild,landmarks=listOf(m))
            WindingHouse.draw(b,road,cells,field,light,293,45,17,x,y,dx,-8f,32f,t,tier)
            check(b.count==b.attempted && b.dropped==0 && b.criticalDrops==0)
            check(b.count<=if(tier>=1600 && room>=480)96 else 56)
            check(b.canFitScene(minOf(room,384)))
            seats=0
            mint=false
            var hash=1
            for(i in 0 until b.count) {
                val k=i*16
                val l=f[k]-dx
                val top=f[k+1]+8f
                val col=(l/32).toInt()
                val row=(top/32).toInt()
                check(col in 6..10 && col!=8 && row in 4..6)
                check(f[k]<f[k+2] && f[k+1]<f[k+3])
                check(f[k+2]-dx<=(col+1)*32 && f[k+3]+8f<=(row+1)*32)
                check(AmberSteps.visible(cells,field,checkNotNull(light),floor(x).toInt()-293,
                    floor(y).toInt()-45,col,row))
                if(l==col*32f && top==5*32f && f[k+2]-dx==l+32f) {
                    check(col==6 || col==10)
                    seats=seats or if(col==6)1 else 2
                }
                if(f[k+9]>.99f && f[k+8]<.6f && f[k+10]>.8f)mint=true
                for(j in 0..15)hash=31*hash+f[k+j].toRawBits()
            }
            return hash
        }
        val before=frame()
        check(seats==3 && !mint && frame(t=19)==before)
        val west=pitLight(293,45,cells,300.5,51.243)
        frame(light=west,x=300.5)
        check(seats==1 && west.at(299,49)>0)
        check((0 until b.count).any { f[it*16+1]+8f==4*32f })
        frame(dx=-17.5f)
        check(seats==3)
        check(frame(room=439)==1 && frame(light=null)==1)
        check(frame(arrival.copy(windingFloor=null))==1 && frame(arrival.copy(archived=true))==1)
        check(frame(x=306.0)==1 && frame(y=55.0)==1)
        wild[14]=3
        check(frame()==1)
        wild[14]=0
        tile(-1,2,2)
        frame()
        check(seats==2)
        tile(-1,2,0,8)
        frame()
        check(seats==2)
        tile(-1,2,0)
        tile(-2,3,3)
        frame()
        check(seats==2 && !mint)
        tile(2,3,3)
        val both=frame()
        check(seats==0 && !mint)
        page[2]=2
        page[24]=3
        page[27]=page[27] or 10240
        val ready=read()
        page[27]=page[27] or 4096
        val moving=read()
        check(ready.lift && !ready.ascending && moving.ascending)
        val lamp=pitLight(293,45,cells,301.5,51.279)
        for(tier in intArrayOf(800,1600,8192)) {
            val parked=frame(ready,tier=tier,light=lamp)
            check(mint && parked!=both && frame(ready,24,tier,lamp)==parked)
            check(frame(moving,0,tier,lamp)==parked)
            check(frame(moving,24,tier,lamp)!=parked)
            check(frame(moving,64,tier,lamp)==parked)
        }
        check(frame(moving,room=479)==frame(moving,tier=800))
        tile(2,3,3,35) // Concealed natural stone is not a paid weight.
        frame(moving)
        check(!mint && seats==0)
        tile(2,3,0)
        frame(moving)
        check(!mint && seats==2)
        tile(-2,3,0)
        check(frame(moving)==before && seats==3 && !mint)
    }
}
