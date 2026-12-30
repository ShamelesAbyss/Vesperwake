// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.util.UUID
import kotlin.math.abs

/** Walk west from a fresh Nullbloom birth. Both trials make the same high
 * miss. Only the time spent waiting on the real stone orchid differs. */
internal object ShuttleJourney {
    fun verify(rt:EidolithNativeRuntime):String {
        val id=UUID(0x1a1a1a1a1a1a1a1aL,0x1a1a1a1a1a1a1a1aL)
        val birth=checkNotNull(rt.forgeBirth(142L,id,0,1,null,IntArray(24),1))
        val pos=DoubleArray(3)
        val meta=LongArray(4)
        val stock=IntArray(6)
        val words=IntArray(640)
        fun trial(wait:Int,life:Int) {
            val sid=rt.worldDecode(birth)
            check(sid>0 && birth.contentEquals(rt.worldEncode()))
            fun step(axis:Double=0.0) {
                check(rt.worldStepTick(axis,false,pos,meta)>=0)
            }
            fun page(key:Int,query:Int=RootsPanel.QUERY)=IntArray(28).also {
                check(rt.waterRoad(sid,key,0,query,it)==0)
            }
            repeat(30){step()}
            repeat(100){step(((41.5-pos[0])/.11).coerceIn(-1.0,1.0))}
            check(abs(pos[0]-41.5)<.03 && meta[0]==130L)
            repeat(wait){step()}
            check(rt.worldReadSnapshot(pos,stock,meta)==0 && stock.all { it==0 })
            val flowers=page(100)
            check(flowers[4]==41 && flowers[5]==2 && flowers[6]==if(wait==540)10 else 15)
            check(BlightFlora.shuttle(flowers)==if(wait==540)-1 else 0)
            val wild=page(0,0x574c4431)
            check(wild[24]==1 && wild[22] and 1==0 && wild[12]==0 && wild[14]==0)
            check(rt.waterRoad(sid,wild[10],258,65536-100,IntArray(28))==1)
            for(tick in 1..212) {
                step()
                if(tick==35 || tick==64) {
                    val n=rt.readLeviathanFrame(words)
                    check(n>=18 && words[1]==1 && words[8] ushr 16 and 255==1)
                    check(words[n-4] and 65535==27 && page(3)[7]==100)
                }
                if(tick==65) {
                    val after=page(100)
                    check(after[6]==if(wait==540)11 else 1)
                    check(BlightFlora.shuttle(after)==-1 && page(3)[7]==life)
                    check(rt.worldTile(41,2)==3 && rt.worldReadSnapshot(pos,stock,meta)==0 && stock.all { it==0 })
                }
            }
            check(page(3)[7]==life-2)
        }
        trial(540,98)
        trial(1000,100)
        return "SHUTTLE_JNI_PASS seed=142 perch=41,2 actor=27 first=98,100 later=96,98 strength=15,1 stone=1 chime=0"
    }
}
