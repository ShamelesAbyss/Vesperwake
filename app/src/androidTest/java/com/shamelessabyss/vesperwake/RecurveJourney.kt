// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs

/** A fresh Tiny 142 expedition. The axe is available from the first
 * warning. The sickle is crafted only after winning that fight. */
internal object RecurveJourney {
    fun verify(runner: Instrumentation): String {
        var rt=EidolithNativeRuntime()
        try {
            check(rt.start())
            val id=0x6969696969696969L
            val sibling=checkNotNull(rt.forgeCreate(38,UUID(id+1,id+1),0,1,null,IntArray(24)))
            var sid=rt.worldDecode(checkNotNull(rt.forgeCreate(142,UUID(id,id),0,1,null,IntArray(24))))
            check(sid>0)
            val pose=DoubleArray(3)
            val meta=LongArray(4)
            val stock=IntArray(6)
            val reply=IntArray(28)
            val field=IntArray(640)
            fun page(n:Int=0)=IntArray(28).also {
                val query=if(n==0)0x574c4431 else RootsPanel.QUERY
                check(rt.waterRoad(sid,n,0,query,it)==0)
                // Page 96 begins with the aligned grove column.
                if(n!=96)check(it[0]==query)
            }
            fun use(n:Int,v:Int) {
                val a=page(n)
                check((3..6).any { a[it]==v } && rt.waterRoad(sid,a[1],v,0,reply)==1)
            }
            fun act(v:Int,arg:Int=0) {
                val a=page()
                check(rt.waterRoad(sid,a[10],v,arg,reply)==1) { "Rejected $v at tick ${meta[0]}" }
            }
            fun step(axis:Double=0.0,jump:Boolean=false) {
                check(rt.worldStepTick(axis,jump,pose,meta)>=0)
            }
            fun walk(column:Int) {
                var stuck=0
                repeat(800) {
                    val x=pose[0]
                    val dx=column+.5-x
                    val ground=meta[2] and 1L!=0L
                    if(abs(dx)<.03 && ground)return
                    step((dx/.11).coerceIn(-1.0,1.0),stuck>=2 && ground)
                    stuck=if(pose[0]==x)stuck+1 else 0
                }
                error("Recurve approach to $column blocked at ${pose[0]}")
            }
            fun save()=checkNotNull(rt.worldEncode())
            fun inventory(moss:Int,earth:Int,stone:Int) {
                check(rt.worldReadSnapshot(pose,stock,meta)==0)
                check(stock.contentEquals(intArrayOf(0,moss,earth,stone,0,0)))
            }
            // Field projectiles may coexist with the single WLD1 throw.
            fun shot():Int {
                val used=rt.readLeviathanFrame(field)
                check(used>=8 && field[0]==0x4c455631 && field[1] in 0..(used-8)/6)
                var index = -1
                for(i in 8 until 8+6*field[1] step 6)if(field[i] and (1 shl 25)!=0) {
                    check(index<0)
                    index=i
                }
                return index
            }
            fun open(bytes:ByteArray,hand:Int) {
                sid=rt.worldDecode(bytes)
                check(sid>0 && bytes.contentEquals(save()))
                check(page()[14]==0 && page(5)[21]==hand && shot()<0)
                val a=page(96)
                check((17..19).all { a[it]==0 } && (24..27).all { a[it]==0 })
            }

            // Cut a real tree, trade a log for earth, and press stone for
            // the oath and its offering. The spare earth pays for the rematch.
            repeat(20) { step() }
            inventory(0,0,0)
            val side=page(4)[21].compareTo(52)
            for(v in 120..123)use(1,v)
            walk(52+4*side)
            repeat(page(1)[19]) { use(1,124);repeat(15) { step() } }
            repeat(30) { step() }
            use(1,125)
            walk(52)
            step()
            for(v in intArrayOf(163,165,165))use(3,v)
            for(y in 2..10) {
                var cuts=0
                while(rt.worldTile(52,y)!=0) {
                    check(++cuts<=32 && rt.worldWorkMine(sid,meta[0]+10000,52,y)>=0)
                    step()
                }
                repeat(14) { step() }
            }
            inventory(1,12,0)
            check(rt.worldCraft(0,4))
            act(81)
            repeat(18) { step() }
            act(83)
            repeat(30) { step() }
            walk(100)
            repeat(2) { step() }
            inventory(1,4,1)
            check(page()[11]==1 && page()[26]==85 && page(5)[21]==0)
            val axe=save()
            act(85)
            for(i in 1..3000) {
                step()
                val w=page()
                when(w[14]) {
                    1 -> act(if(w[19]%2==1)86 else 87)
                    3 -> if(w[8]==88)act(88)
                    4 -> { act(89); break }
                }
            }
            check(page()[23]==1)
            inventory(4,4,0)
            check(rt.worldCraft(0,2))
            for(pattern in intArrayOf(12,27)) {
                for(i in 0 until page(5)[27]) {
                    if(page(5)[15]==pattern)break
                    use(5,211)
                }
                check(page(5)[15]==pattern)
                use(5,212)
            }
            use(5,213)
            inventory(3,0,1)
            val sickle=save()

            fun trial(kind:Int,dir:Int,guard:Boolean):ByteArray {
                open(if(kind==1)axe else sickle,if(kind==1)0 else 27)
                act(85)
                var wait=0
                while(page()[14]!=1) { check(++wait<=60);step() }
                val start=meta[0]
                val tell=page()
                val kit=page(5)
                check(tell[11]==1 && tell[12]==180 && tell[15]==180)
                check(page(96)[24]==(4096 or (kind shl 8) or 120))
                // Normalized stick vectors. Point straight into the floor
                // for the obstructed throw and guard at exactly the same time.
                val aim=((60*dir) shl 16) or ((if(dir==0)100 else -80) and 65535)
                act(263,aim)
                check(rt.waterRoad(sid,tell[10],263,aim,reply)==0)
                val paid=if(kind==1)60 else 75
                val contact=if(kind==1)47 else 48
                val caught=dir!=0 && guard
                val expires=when {
                    dir==0 -> if(kind==1)4 else 3
                    caught -> contact
                    else -> 48
                }
                var frames=0
                var atGrip=ByteArray(0)
                for(t in 0..contact+8) {
                    if(t==43 && guard)act(262)
                    val a=page(96)
                    val w=page()
                    val i=shot()
                    check(meta[0]==start+t && w[14]==1 && w[12]==180 && w[16]==tell[16])
                    check(a[24] and 255==minOf(120,paid+t))
                    val grip=if(caught && t>=contact)contact+8-t else 0
                    check(a[24] ushr 16==grip+(if(grip>0 && dir<0)16 else 0))
                    if(guard && t>=43) {
                        val saving=if(caught && t>=contact)18 else 0
                        check(a[17]==24-(t-43) && a[19]==48-(t-43)-saving)
                    } else check(a[17]==0 && a[19]==0)
                    val panel=RootsPanel(5,kit,IntArray(0),IntArray(0),worn=kit[17],guarding=a[17],
                        guardRest=a[19],focusWord=a[24],castX=a[25],castY=a[26],castWord=a[27])
                    check(Recurve.caught(panel)==grip)
                    val cue=Recurve.cue(panel,w[14],w[15])
                    check((cue!=null)==(grip>0 || t in 33 until expires && a[19]==0))
                    if(t<expires) {
                        check(i>=0 && field[i]==((1 shl 25) or kind))
                        check(field[i+1]==a[25] && field[i+2]==a[26])
                        check(a[27] and 65535==kind+(t shl 4) && Recurve.age(panel)==t)
                        if(dir!=0) {
                            val sign=if(t>32)-dir else dir
                            check(field[i+3]*sign>0 && (a[27] shl 8 shr 24)*sign>0)
                        }
                    } else check(i<0 && (25..27).all { a[it]==0 })
                    val base=TrailPose.choose(panel,meta[2] and 1L!=0L,false,false,meta[0],true,
                        wild=w)
                    val shown=Recurve.layer(base,panel,true)
                    if(shown.recurve && dir!=0) {
                        check(Recurve.left(panel,shown,dir>0)==(dir<0))
                        frames=frames or (1 shl shown.recurveStep)
                    }
                    if(grip==8)atGrip=save()
                    if(t<contact+8)step()
                }
                if(caught)check(frames==255 && atGrip.isNotEmpty())
                else check(frames and 192==0)
                if(guard) {
                    // Prove the actual Guard button reopens on the earlier
                    // beat. A floor impact still needs the full cooldown.
                    val next=43+if(caught)30 else 48
                    repeat(next-1-contact-8) { step() }
                    check(page(96)[19]==1 && rt.waterRoad(sid,page()[10],262,0,reply)==0)
                    step()
                    check(meta[0]==start+next && page(96)[19]==0)
                    act(262)
                    check(page(96)[17]==24 && page(96)[19]==48)
                }
                return atGrip
            }
            for(kind in 1..2) {
                trial(kind,0,true)
                trial(kind,1,false)
                trial(kind,-1,true)
                val caught=trial(kind,1,true)
                runner.runOnMainSync { rt.close() }
                rt=EidolithNativeRuntime()
                check(rt.start())
                open(caught,if(kind==1)0 else 27)
                if(kind==1)inventory(1,4,1) else inventory(3,0,1)
            }
            open(sibling,0)
            inventory(0,0,0)
            check(meta[0]==0L && page()[23]==0)
            return "RECURVE_JNI_PASS seed=142 axe=47 sickle=48 sides=2 saving=18 frames=8 miss=2 blocked=2 cold=2 sibling=1"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
