// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Host companion to the wind tower walk. */
fun main() {
    val wild=IntArray(28).apply { this[0]=0x574c4431 }
    val a=IntArray(28).apply {
        this[2]=1
        this[3]=-195
        this[4]=-7
        this[5]=-9
        this[13]=1
        this[16]=-7
        this[20]=0x534b02
        this[21]=-192
        this[22]=-47
        this[27]=0x54524c31
    }
    val batch=LumenQuadBatch(1)
    fun road()=WaterRoad(a,1,wild)
    a[0]=63
    check(road().skyNotice && "Bring two blocks" in road().status().orEmpty())
    a[0]=64; a[7]=1
    check(road().actionable && "E 3" in road().status().orEmpty())
    road().horizon(batch,100f,80f,-194.5,-7.0,20f,15L)
    check(batch.count==1 && batch.floats[7]==11f && batch.floats[9]==3f)
    a[0]=69; a[3]=-192; a[4]=-47; a[5]=-48; a[7]=0
    a[8]=3; a[9]=6; a[20]=0x534b03
    check("Climb straight" in road().status().orEmpty())
    a[9]=-4
    for(dx in -6..6) {
        a[8]=dx
        val hint=road().status().orEmpty()
        check((if(dx==0)"Release" else if(dx<0)"Steer W" else "Steer E") in hint)
    }
    a[8]=0; a[9]=0; a[0]=63
    check("Brace the sky bell" in road().status().orEmpty())
    a[7]=1; a[0]=64
    for(i in 0..239){
        batch.clear()
        road().horizon(batch,100f,80f,-191.5,-47.0,20f,i.toLong())
        check(batch.count==1 && batch.floats[7]==7f && batch.dropped==0)
        check(batch.floats[0]==100f && batch.floats[1]==80f)
    }
    wild[14]=1
    check(!road().skyNotice)
    wild[14]=0
    a[13]=0
    check("Repair" in road().status().orEmpty())
    a[2]=3
    check(!road().skyNotice)
    a[2]=1; a[20]=0
    check(!road().skyNotice)
    println("Sky tower pointers, commands, suppression and 240 native descriptors passed")
}
