// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.util.UUID

/** Two histories of the same earned bank, through the unmodified runtime. */
internal object MinnowJourney {
    fun verify(rt:EidolithNativeRuntime):String {
        val id=0x0909090909090909L
        val start=checkNotNull(rt.forgeBirth(54L,UUID(id,id),0,1,null,IntArray(24),0))
        var sid=rt.worldDecode(start)
        check(sid>0)
        val pose=DoubleArray(3)
        val stock=IntArray(6)
        val meta=LongArray(4)
        val result=IntArray(28)
        fun waitTicks(n:Int)=repeat(n) { check(rt.worldStepTick(0.0,false,pose,meta)>=0) }
        fun open(bytes:ByteArray) {
            val old=sid
            sid=rt.worldDecode(bytes)
            check(sid>0 && sid!=old && bytes.contentEquals(rt.worldEncode()))
        }
        fun save()=checkNotNull(rt.worldEncode())
        fun page(n:Int)=IntArray(28).also { check(rt.waterRoad(sid,n,0,RootsPanel.QUERY,it)==0) }
        fun action(p:IntArray,v:Int)=rt.waterRoad(sid,p[1],v,0,result)
        fun act(n:Int,v:Int) {
            val p=page(n)
            check(p.slice(3..6).contains(v) && action(p,v)==1) { "$v at ${pose.contentToString()} ${p.contentToString()}" }
        }
        fun ledger(moss:Int,lumen:Int) {
            check(rt.worldReadSnapshot(pose,stock,meta)==0)
            check(stock[1]==moss && stock[4]==lumen)
        }
        waitTicks(30)
        ledger(0,0)
        for(i in 1..145)check(rt.worldStepTick(1.0,i%37==0,pose,meta)>=0)
        waitTicks(12)
        check(pose[0] in 46.0..<47.0)
        for(v in 120..123)act(1,v)
        val tree=page(1)
        check(tree[15]==44 && tree[16]==6 && tree[19]==3)
        repeat(tree[19]) { act(1,124);waitTicks(15) }
        waitTicks(25)
        act(1,125)
        val fork=save()
        for(plant in listOf(false,true)) {
            open(fork)
            if(plant)act(1,126)
            check(rt.worldWorkMine(sid,meta[0],45,6)==3)
            waitTicks(20)
            ledger(1,0)
            check(!OceanLine.shaded(page(3)))
            waitTicks(3600)
            open(save())
            check(OceanLine.shaded(page(3))==plant)
            act(3,169)
            waitTicks(421)
            val fish=page(3)
            check(OceanLine.shaded(fish)==plant)
            check(fish.slice(3..6).contains(170)==plant)
            check(action(fish,170)==if(plant)1 else 0)
            check(action(fish,170)==0)
            open(save())
            if(plant)ledger(0,1) else ledger(1,0)
        }
        return "MINNOW_JNI_PASS seed=54 bank=46,6 plant=0,1 tick=421 moss=1,0 lumen=0,1 reopen=2"
    }
}
