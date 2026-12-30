// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object VelvetdeepChecks {
    private fun continuousCrown() {
        val batch=LumenQuadBatch(VelvetdeepArt.LIMIT)
        batch.artReady=true
        for(side in intArrayOf(-1,1)) for(height in 8..10) for(u in floatArrayOf(30f,40f,48f,60f)) {
            batch.clear()
            VelvetdeepArt.draw(batch,640.5f,360.5f,-18.5,43.25,u,-19,44,side,44-height,1,15,239,true,true)
            check(batch.count==VelvetdeepArt.LIMIT)
            val q=batch.floats
            for(i in 0..5) {
                // Three halos precede the six successive cuts of the crown.
                val j=(3+i)*16
                val left=(832+148*i).toFloat()
                val a=q[j+4]*512f
                val b=q[j+6]*512f
                check((b-a)*side>0 && minOf(a,b)-left in 0.01f..0.02f)
                check(left+144-maxOf(a,b) in 0.01f..0.02f)
                check(q[j+5]*512f-66 in 0.01f..0.02f && 102-q[j+7]*512f in 0.01f..0.02f)
                if(i>0) check(q[j+1]==q[j-16+3] && q[j]==q[j-16] && q[j+2]==q[j-16+2])
            }
        }
    }

    fun verify() {
        continuousCrown()
        FungalClearingChecks.verify()
        val p=IntArray(28)
        intArrayOf(0x56454c31,-19,44,-1,-24,34,36,-18,43,1,15,239,1).copyInto(p,15)
        check(Velvetdeep.read(p.copyOf(27))==null && Velvetdeep.read(p.copyOf(29))==null)
        for(i in 15..27)for(bad in intArrayOf(Int.MAX_VALUE,Int.MIN_VALUE)) {
            val clone=p.copyOf()
            clone[i]=bad
            check(Velvetdeep.read(clone)==null)
        }
        for((i,v) in listOf(15 to 0,18 to 0,19 to -23,20 to 37,21 to 35,22 to -20,
            23 to 44,24 to 4,25 to 21,26 to 240,27 to 2)) {
            val clone=p.copyOf()
            clone[i]=v
            check(Velvetdeep.read(clone)==null)
        }
        val frame=checkNotNull(Velvetdeep.read(p))
        check(frame.active && frame.hint.contains("Pruning"))
        p[27]=0
        check(frame.active && !checkNotNull(Velvetdeep.read(p)).active)
        val wall=LumenQuadBatch(4)
        val room=LumenQuadBatch(VelvetdeepArt.LIMIT)
        val small=LumenQuadBatch(VelvetdeepArt.LIMIT-1)
        for(i in 0..2) {
            wall.rect(if(i==0)352f else 496f,436f,48f,0f,0,9)
            wall.floats[16*i+5]=if(i==1)12f else 15f
            wall.floats[16*i+8]=((1 shl 18) or (1 shl 22) or 1).toFloat()
        }
        fun show(f:Velvetdeep,b:LumenQuadBatch,motion:Boolean=false)=
            f.paint(b,wall,0,3,520f,340f,-18.0,42.0,48f,motion)
        check(!show(frame,small) && small.count==0 && small.dropped==0)
        room.artReady=false
        check(!show(frame,room) && wall.floats[41]==0f)
        room.artReady=true
        check(show(frame,room) && room.count==VelvetdeepArt.LIMIT && room.dropped==0)
        check(wall.floats[9]==0f && wall.floats[25]==0f && wall.floats[41]==1f)
        val still=room.floats.copyOf()
        room.clear()
        p[27]=1
        p[26]=120
        val later=checkNotNull(Velvetdeep.read(p))
        check(show(later,room) && still.contentEquals(room.floats))
        room.clear()
        check(show(later,room,true) && !still.contentEquals(room.floats))
        p[18]=1
        p[19]= -14
        p[22]= -20
        p[27]=0
        val east=checkNotNull(Velvetdeep.read(p))
        val cap=VelvetdeepArt.LIMIT+LoomThread.LIMIT
        val silk=LumenQuadBatch(cap+1)
        val tight=LumenQuadBatch(cap)
        for(side in intArrayOf(-1,1)) for(zone in 1..3) {
            p[18]=side
            p[19]=p[16]+side*5
            p[22]=p[16]-side
            p[24]=zone
            p[27]=0x4c4f4f4d
            for(phase in 0..239) {
                p[26]=phase
                val cue=checkNotNull(Velvetdeep.read(p))
                check(cue.silk && !cue.active && "Jump again" in cue.hint)
                silk.clear()
                check(show(cue,silk,true) && silk.count==cap && silk.dropped==0)
                for(i in VelvetdeepArt.LIMIT until cap) {
                    val off=i*16
                    check(silk.floats[off]<silk.floats[off+2] && silk.floats[off+1]<silk.floats[off+3])
                }
                silk.clear()
                check(show(cue,silk))
                if(phase==0) {
                    val frozen=silk.floats.copyOf()
                    p[26]=177
                    silk.clear()
                    check(show(checkNotNull(Velvetdeep.read(p)),silk) && frozen.contentEquals(silk.floats))
                    tight.clear()
                    check(show(cue,tight) && tight.count==VelvetdeepArt.LIMIT && tight.dropped==0)
                }
            }
        }
        silk.clear()
        check(show(east,silk) && silk.count==cap-10 && silk.dropped==0)
        room.clear()
        check(show(east,room) && east.hint.contains("right") && room.dropped==0)
    }
}
