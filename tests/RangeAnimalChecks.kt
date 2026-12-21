// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Host-only WLD1 publication replay, through the production scene encoder. */
fun main(){
    val maskSet=mutableSetOf<Set<Pair<Int,Int>>>()
    val packet=IntArray(28)
    val b=LumenQuadBatch(64)
    val road=WaterRoad(IntArray(28).apply { this[27]=0x54524c31 },9L,packet)
    var peak=0
    for(kind in 4..43){
        packet[1]=kind
        for(direction in listOf(-1,1))for(intent in listOf(1,3,8,9,10,11,12))for(t in 0 until 240 step 8){
            packet[4]=direction
            packet[5]=intent
            packet[7]=t
            b.clear()
            road.animal(b,128f,128f,0.0,0.0,38f,true)
            check(b.count in 1..44 && b.dropped==0)
            peak=maxOf(peak,b.count)
            for(i in 0 until b.count){
                val s=i*16
                check(b.floats[s+2]>b.floats[s] && b.floats[s+3]>b.floats[s+1])
            }
            val native=LumenQuadBatch(1)
            val original=packet.copyOf()
            road.animal(native,128f,128f,0.0,0.0,38f,true,nativeField=true)
            check(native.count==1 && native.flags[0]==8 && native.floats[15]==3f)
            check(native.floats[4]==kind.toFloat() && native.floats[5]==direction.toFloat())
            check(native.floats[6]==intent.toFloat() && native.floats[3]==t.toFloat())
            check(native.floats[10]==0f)
            if(t==0)for(mark in listOf(1,32768,-1,32769)){
                native.clear()
                road.animal(native,128f,128f,0.0,0.0,38f,true,nativeField=true,homeMark=mark)
                check(native.count==1 && native.floats[10]==if(mark in 1..32768)mark.toFloat() else 0f)
            }
            check(packet.contentEquals(original))
            if(intent==8)check(road.status()?.contains("Move")==true)
            if(direction==1 && intent==1 && t==0){
                val shape=mutableSetOf<Pair<Int,Int>>()
                for(i in 0 until b.count){
                    val s=i*16
                    for(y in b.floats[s+1].toInt() until b.floats[s+3].toInt())
                        for(x in b.floats[s].toInt() until b.floats[s+2].toInt())
                            shape+=x to y
                }
                check(maskSet.add(shape))
                val full=LumenQuadBatch(b.count-1)
                road.animal(full,128f,128f,0.0,0.0,38f,true)
                check(full.count==0 && full.dropped==0)
            }
        }
    }
    check(maskSet.size==40)
    println("40 wildlife masks, 16,800 poses, peak $peak / 44")
}
