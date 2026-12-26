// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.MobileInput
import com.shamelessabyss.vesperwake.core.nightLayout
import com.shamelessabyss.vesperwake.core.swapActions
import com.shamelessabyss.vesperwake.SaddleFlick.Result

/** JVM command checks against the same Vulkan encoder used by the Android frame. */
object LeviathanSceneChecks {
    private const val HUNT = 1 shl 25

    private fun wild(boss: Int = 0, phase: Int = if (boss == 0) 0 else 1) = IntArray(28).apply {
        this[0] = 0x574c4431
        this[11] = boss
        this[14] = phase
    }

    private fun frame(shots: Int = 0, links: Int = 0, animals: Int = 0) =
        IntArray(8 + 6*shots + 3*links + 4*animals).apply {
            this[0] = 0x4c455631
            this[1] = shots
            this[2] = links
            this[3] = animals
        }

    private fun decode(data: IntArray, boss: Int = 0) =
        checkNotNull(LeviathanScene.decode(data, data.size, wild(boss)))

    private fun LeviathanScene.bg(b: LumenQuadBatch, motion: Boolean = true) {
        b.clear()
        background(b, 320f, 180f, 0.0, 0.0, 32f, 0.0, 257L, motion)
    }

    private fun LeviathanScene.fg(b: LumenQuadBatch, latest: RootsPanel? = null, motion: Boolean = true) {
        b.clear()
        shots(b, 320f, 180f, 0.0, 0.0, 32f, latest, motion)
    }

    private fun verifySaddle() {
        // Press the real remappable socket. The two other thumbs stay on
        // their own grips through UP, cancel and high-speed coalesced input.
        var swipes=0
        val panes=listOf(Triple(320,520,1f),Triple(640,320,1f),Triple(1080,2424,2.625f),
            Triple(2076,2152,2.625f),Triple(2152,2076,2.625f))
        for((width,height,density) in panes)for(mirror in listOf(false,true))
            for(lower in listOf(false,true))for(scale in listOf(100,135)){
                val layout=nightLayout(width,height,density,lower,mirror,scale)
                val pad=MobileInput()
                val side=if(mirror).8 else .2
                val radius=minOf(width,height)/18.0
                val y=height*.8
                pad.configure(width.toDouble(),height.toDouble(),radius,mirrored=mirror)
                pad.armMining(true,automatic=false)
                check(pad.down(2,width*side,y) && pad.move(2,width*side-radius*.8,y))
                check(pad.down(6,width*(1-side),y) && pad.move(6,width*(1-side),y-radius*.8))
                val before=pad.snapshot()
                check(before.aimActive && before.moveAxis<0 && !before.mineRequested)
                for(deck in listOf(layout,layout.swapActions(9,6))) {
                    val box=deck.boxes[9]
                    val x=box.w*.5f
                    val h=box.h*.5f
                    val grip=SaddleFlick()
                    fun down()=check(grip.begin(11,x,h,1000L,box.w,box.h,density,(8*density).toInt()))
                    for(sign in listOf(-1,1))for(up in listOf(false,true)){
                        down()
                        check(!grip.begin(3,x,h,1000L,box.w,box.h,density,8))
                        check(grip.sample(3,x+box.w,h,1010L,true)==Result.WAIT)
                        check(grip.sample(11,x+sign*3*density,h,1014L,false)==Result.WAIT)
                        val stop=x+sign*box.w*.42f
                        check(box.x+stop in 0f..width.toFloat())
                        check(grip.sample(11,stop,h+density*3,1060L,up)==if(sign<0)Result.LEFT else Result.RIGHT)
                        check(grip.sample(11,x-sign*box.w,h,1100L,true)==Result.WAIT)
                        check(grip.owner<0 && pad.snapshot()==before)
                        swipes++
                    }
                    down()
                    check(grip.sample(11,x+3*density,h-density*2,1120L,true)==Result.TAP)
                    down()
                    check(grip.sample(11,x+box.w,h,1350L,true)==Result.CANCEL)
                    down()
                    check(grip.sample(11,x,h-box.h*.32f,1080L,false)==Result.CANCEL)
                    check(grip.sample(11,x+box.w,h,1110L,true)==Result.WAIT)
                    down()
                    check(grip.sample(11,x+box.w*.4f,h+box.h*.4f,1090L,true)==Result.CANCEL)
                    down()
                    grip.cancel()
                    check(grip.sample(11,x+box.w,h,1090L,true)==Result.WAIT)
                    down()
                    check(grip.sample(11,Float.NaN,h,1010L,true)==Result.CANCEL)
                }
                check(pad.up(6) && pad.up(2) && !pad.snapshot().mineRequested)
            }
        val press=SaddlePress(4,9,2,true)
        val request=EvadeRequest(press,-1,101)
        check(request.valid(101,4,9,2) && request.valid(107,4,9,2))
        check(!request.valid(100,4,9,2) && !request.valid(108,4,9,2))
        check(!request.valid(102,3,9,2) && !request.valid(102,4,10,2) && !request.valid(102,4,9,3))
        check(!EvadeRequest(press.copy(ready=false),1,101).valid(101,4,9,2))
        for(bad in listOf(-2,0,2,260,267))check(!EvadeRequest(press,bad,101).valid(101,4,9,2))
        println("SADDLE_PASS $swipes flicks, concurrent aim and movement, mirrored and swapped buttons, no tap leakage")
    }

    private fun verifyEvade() {
        fun road(ride:Boolean=false,hook:Boolean=false,guard:Int=0,low:Boolean=false,dead:Boolean=false,
                 hunt:Boolean=false,verb:Int=0):WaterRoad {
            val panel=RootsPanel(0,IntArray(28).apply { this[7]=if(dead)0 else 4 },
                intArrayOf(),intArrayOf(),guarding=guard,guardRest=17,riding=ride,hooked=hook,crouched=low)
            return WaterRoad(IntArray(28).apply{ this[27]=0x54524c31;this[0]=verb },3L,wild(if(hunt)1 else 0),panel)
        }
        val live=road()
        check(evadeState(live,null)==EvadeState.READY)
        for(other in listOf(null,road(hunt=true),road(dead=true),road(verb=11)))
            check(evadeState(other,null)==EvadeState.HIDDEN)
        for(other in listOf(road(guard=1),road(ride=true),road(hook=true),road(low=true)))
            check(evadeState(other,null)==EvadeState.BLOCKED)
        for(byte in 0..255) {
            val word=byte shl 24
            val rest=byte and 63
            val side=byte ushr 6
            val valid=rest<=48 && (side==0 || side in 1..2 && rest>=38)
            val header=LeviathanScene.decode(frame().apply { this[5]=word },8,wild())
            check((header!=null)==(valid && rest>0))
            val combined=frame(animals=1).apply { this[5]=word or (17 shl 16) or (8 shl 8) or 2 }
            val read=decode(combined)
            check(read.riposte==8 && read.recovery==17)
            check(read.evadeRest==if(valid)rest else -1)
            check(read.evadeDirection==when{!valid || side==0->0;side==1->-1;else->1})
            check(read.evading==(valid && side!=0 && rest>=42))
            check(evadeState(live,read)==when{!valid->EvadeState.BLOCKED;rest>0->EvadeState.REST;else->EvadeState.READY})
            val boss=decode(combined,3)
            check(boss.evadeRest==0 && boss.evadeDirection==0 && !boss.evading)
        }
        println("EVADE_PASS all 256 LEV1 flags, empty field, hunt, mount, guard, crouch, hook and death gates")
    }

    @JvmStatic fun main(args: Array<String>) {
        verifySaddle()
        verifyEvade()
        val b = LumenQuadBatch(1536, 320)
        val sample = frame(1, 1, 1)
        fun rejected(src: IntArray, used: Int = src.size, w: IntArray = wild()) =
            check(LeviathanScene.decode(src, used, w) == null)
        rejected(frame())
        rejected(IntArray(1))
        for (used in -1 until sample.size) rejected(sample, used)
        rejected(sample, sample.size+1)
        rejected(sample + 0)
        rejected(sample.copyOf().apply { this[0]++ })
        rejected(sample, w = wild(3, 4))
        rejected(sample, w = IntArray(28))
        rejected(sample, w = wild(11))
        for (j in 1..3) for (n in intArrayOf(-1, Int.MIN_VALUE, Int.MAX_VALUE))
            rejected(sample.copyOf().apply { this[j] = n })
        rejected(frame(65))
        rejected(frame(links = 17))
        rejected(frame(animals = 33))

        // Mixed packet with nonzero offsets. Modifying the reused JNI buffer
        // must not alter a previously published render frame.
        val scratch = sample.copyOf(640)
        intArrayOf(4, -64, 32, 960, 0, 12, 0, 0, 0, 34 or (7 shl 16), 64, -64, 20)
            .copyInto(scratch, 8)
        val live = checkNotNull(LeviathanScene.decode(scratch, sample.size, wild()))
        scratch.fill(0)
        live.bg(b)
        check(b.count == 15 && b.flags[0] == 8 && b.dropped == 0)
        val f = b.floats
        check(f[0] == 352f && f[1] == 148f && f[2] == 32f && f[3] == 17f)
        check(f[4] == 34f && f[5] == -1f && f[6] == 8f && f[7] == 0f && f[8] == 1f)
        check(f[9] in 0f..15f && f[10] == 0f && f[15] == 3f)
        check(f[14*16+2] == 352f) // half-health bar ends at centre
        live.bg(b, false)
        check(f[3] == 0f && f[8] == 0f && b.count == 15)
        live.fg(b)
        check(b.count == 6 && b.flags[0] == LumenQuadBatch.FX_WEAPON_TRAIL)
        check(b.flags[4] == LumenQuadBatch.FX_EMISSIVE_GLOW)
        check(f[4*16] == 282f && f[4*16+1] == 190f && f[0] < f[4*16])
        live.fg(b, motion = false)
        check((0 until b.count).all { b.flags[it] == 0 })

        val attack = frame(animals = 5)
        intArrayOf(11 or (8 shl 16), -64, 64, 40, 3, 0, 0, 40, 44, 0, 0, 40,
            8, 64, 64, 0, 9, Int.MAX_VALUE, 0, 40).copyInto(attack, 8)
        decode(attack).bg(b)
        check(b.count == 4 && f[5] == 1f && f[6] == 9f)
        decode(attack, 1).bg(b)
        check(b.count == 0)

        // Only the exact latest hunt record is already covered by Aurelia.
        val volley = frame(5)
        intArrayOf(HUNT+4, -64, 0, 12, 0, 8, HUNT+4, -64, 0, 12, 0, 8,
            4, -64, 0, 12, 0, 8, HUNT+4, 200, 0, 12, 0, 8, 13, 0, 0, 12, 0, 8)
            .copyInto(volley, 8)
        fun cast(burst: Boolean) = RootsPanel(0, IntArray(28), IntArray(0), IntArray(0),
            castX = -64, castY = 0, castWord = if (burst) 0x1004 else 4)
        val hunt = decode(volley, 2)
        hunt.fg(b, cast(false))
        check(b.count == 18)
        hunt.fg(b, cast(true))
        check(b.count == 24)
        hunt.fg(b)
        check(b.count == 24)
        decode(volley).fg(b)
        check(b.count == 6)

        val chain = frame(links = 3)
        intArrayOf(0, 0, 0, -90, 0, 1, -180, 0, 2).copyInto(chain, 8)
        for (boss in 0..10) {
            decode(chain, boss).bg(b)
            check(b.count == if (boss == 2 || boss == 3 || boss == 6) 12 else 0)
        }
        val shortChain = LumenQuadBatch(5)
        decode(chain, 2).bg(shortChain)
        check(shortChain.count == 0 && shortChain.dropped == 0)

        // A native parry changes ownership, even while the kind remains 7.
        val returned = frame(2)
        intArrayOf(7, 64, 0, 960, 0, 7, 7 or (1 shl 16), -64, 0, -960, 0, 7).copyInto(returned, 8)
        decode(returned).fg(b)
        check(b.count == 12)
        check(f[4*16+8] > f[4*16+9] && f[10*16+8] < f[10*16+9])
        check(f[0] > f[4*16] && f[6*16] < f[10*16])

        val crowded = frame(64, 16, 32)
        for (j in 0 until 64) {
            intArrayOf(j%13, 64, 64, 64, 0, 8).copyInto(crowded, 8+6*j)
        }
        for (j in 0 until 32) {
            intArrayOf(4+j, 64, 64, 40).copyInto(crowded, 8+64*6+16*3+4*j)
        }
        val max = decode(crowded)
        max.fg(b)
        check(b.count == 384 && b.dropped == 0)
        max.bg(b)
        check(b.count == 4 && (0..3).all { b.flags[it] == 8 })

        // A lone remaining pair goes to the hostile shot, even if packed last.
        crowded[8+63*6] = 7 or (1 shl 16)
        crowded[9+63*6] = -64
        val small = LumenQuadBatch(322, 320)
        decode(crowded).fg(small)
        check(small.count == 2 && small.floats[2] < 320f)
        repeat(320) { small.rect(0f, 0f, 1f, 1f, -1, LumenQuadBatch.FLAG_CRITICAL) }
        check(small.count == 322 && small.dropped == 0)

        val stuck = frame(3)
        intArrayOf(1 shl 24, 0, 0, 600, -400, 3, 0, Int.MAX_VALUE, 0, 64, 0, 7,
            2, 0, Int.MIN_VALUE, 64, 0, 7).copyInto(stuck, 8)
        decode(stuck).fg(b)
        check(b.count == 2)
        println("LEV1 projection, contacts, wind-up, chain, cast ownership and HUD budget passed")
    }
}
