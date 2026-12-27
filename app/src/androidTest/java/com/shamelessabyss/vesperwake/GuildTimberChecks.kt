// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Exercise the ordinary RRT1 soil pass, including the native roof queue. */
internal object GuildTimberChecks {
    fun verify() {
        val middle=88
        val floor=-2
        val masks=IntArray(112)
        val tiles=IntArray(9*8)
        val field=ByteArray(tiles.size*2)
        fun tile(at:Int,raw:Int) {
            tiles[at]=raw and 7
            field[at]=raw.toByte()
        }
        fun face(c:Int,r:Int,value:Int) {
            val index=c*7+r/4
            val shift=8*(r%4)
            masks[index]=(masks[index] and (255 shl shift).inv()) or (value shl shift)
        }
        for(i in 0..2) {
            tile(21+i,3)
            face(7+i,11,if(i==1)19 else 18)
            face(7+i,12,18)
        }
        val panel=RootsPanel(0,IntArray(28),IntArray(0),masks)
        fun room(kind:Int=0,hand:Int=-1,service:Int=3,bits:Int=511,faults:Int=0,stage:Int=2)=
            Gatehouse(middle-3*hand,floor,hand,kind,stage,bits,faults,service)
        val hud=320
        val later=128
        fun paint(g:Gatehouse?,ready:Boolean=true,u:Float=24f,cx:Double=88.5,
                  geo:ByteArray?=field,space:Int=64):LumenQuadBatch {
            val b=LumenQuadBatch(space+later+hud,hud)
            b.holdForLater(later)
            b.artReady=ready
            panel.soil(b,160f,112f,cx,floor-1.0,u,middle+.5,floor-.72,tiles,9,8,
                middle-4,floor-5,0,geo,listOfNotNull(g))
            check(b.dropped==0 && b.attempted==b.count)
            b.holdForLater(0)
            check(b.canFitScene(later))
            return b
        }
        fun same(a:LumenQuadBatch,b:LumenQuadBatch) {
            check(a.count==b.count && a.flags.contentEquals(b.flags) && a.floats.contentEquals(b.floats))
        }
        fun fallback(g:Gatehouse=room())=same(paint(g),paint(g,ready=false))
        val designs=mutableSetOf<Int>()
        val plain=paint(null)
        check(plain.count==39 && plain.flags[38]==10)
        for(kind in 0..2) {
            val full=paint(room(kind))
            check(designs.add(full.floats.contentHashCode()))
            for(hand in intArrayOf(-1,1))for(service in 2..4) {
                val g=room(kind,hand,service)
                same(full,paint(g))
                for(u in floatArrayOf(10f,17.375f,48f)) {
                    val b=paint(g,u=u,cx=88.75,space=39)
                    check(b.count==39 && b.flags[38]==10)
                    val normal=paint(null,u=u,cx=88.75,space=39)
                    for(j in 38*16 until 39*16)check(b.floats[j]==normal.floats[j])
                    check(b.floats[0]==160f-1.75f*u && b.floats[2]==160f+1.25f*u)
                    for(i in 0 until GuildTimber.LIMIT) {
                        val a=i*16
                        val f=b.floats
                        check(b.flags[i]==0 && f[a]<f[a+2] && f[a+1]<f[a+3])
                        check(f[a]>=160f-1.75f*u && f[a+2]<=160f+1.25f*u)
                        check(f[a+1]>=112f-u && f[a+3]<=112f+u)
                    }
                }
            }
        }
        same(paint(room(),u=9f),paint(null,u=9f))
        same(paint(room(),geo=null),paint(null,geo=null))
        same(paint(room(),geo=ByteArray(tiles.size)),paint(null,geo=ByteArray(tiles.size)))
        for(stage in 0..1)fallback(room(stage=stage,service=0))
        for(fault in intArrayOf(1,2,4,8))fallback(room(faults=fault,service=1))
        for(i in 0..8)fallback(room(service=1,bits=511 xor (1 shl i)))
        // A fresh terrain sample can veto a stale GAT1 before its next read.
        for(i in 0..2) {
            for(raw in intArrayOf(0,35,4)) {
                tile(21+i,raw)
                fallback()
            }
            tile(21+i,3)
            for(j in 0..1) {
                face(7+i,11+j,0)
                fallback()
                face(7+i,11+j,if(j==0 && i==1)19 else 18)
                val at=30+j*9+i
                for(raw in intArrayOf(3,4,8)) {
                    tile(at,raw)
                    fallback()
                }
                tile(at,0)
            }
        }
        for(c in intArrayOf(6,10)) {
            face(c,11,18)
            fallback()
            face(c,11,0)
        }
        println("GUILD_TIMBER_PASS three trades, both sides, damaged walls, wet bays, roof and HUD reserve")
    }
}
