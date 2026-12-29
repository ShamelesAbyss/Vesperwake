// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.util.Log
import java.util.UUID
import kotlin.math.abs

/** Detached Tiny 541 expedition. All checkpoints stay in memory. */
internal object WatersignJourney {
    fun verify(runner: Instrumentation):String {
        if(!BuildConfig.EIDOLITH_NATIVE)return ""
        val refuge=listOf(
            WindGuardJourney.verify(runner),
            MasonJourney.verify(runner),
            TwinLampJourney.verify(runner),
            TwinLampJourney.verifyReliquary(runner),
            PitJourney.verify(runner),
            GateJourney.verify(runner),
            LanternJourney.verify(runner),
            BelfryJourney.verify(runner),
            SightglassJourney.verify(runner),
            HighboughJourney.verify(runner),
            LongpointJourney.verify(runner),
            GlassreefJourney.verify(runner),
            OvertonesJourney.verify(runner),
            CindercombJourney.verify(runner),
            EchohoverJourney.verify(runner),
            WingoverJourney.verify(runner),
            StormglassJourney.verify(runner),
            SquallJourney.verify(runner),
            HedgerowJourney.verify(runner),
            WhalefallJourney.verify(runner),
            HollowSunJourney.verify(runner),
            PivotJourney.verify(runner),
            RecurveJourney.verify(runner),
            FletchingJourney.verify(runner),
            StarwellJourney.verify(runner),
            VellumJourney.verify(runner),
        ).joinToString("\n")
        var runtime = EidolithNativeRuntime()
        try {
            check(runtime.start())
            val id = 0x5656565656565656L
            val start = checkNotNull(runtime.forgeCreate(541, UUID(id, id), 0, 1, null, IntArray(24)))
            var sid = runtime.worldDecode(start)
            check(sid > 0)
            val pose = DoubleArray(3)
            val meta = LongArray(3)
            val page = IntArray(28)
            val scratch = IntArray(28)
            fun read(number: Int) {
                check(runtime.waterRoad(sid, number, 0, RootsPanel.QUERY, page) == 0)
            }
            fun grove(verb: Int) {
                read(1)
                val slot = (3..6).first { page[it] == verb }
                check(runtime.waterRoad(sid, page[1], verb, slot + 3, scratch) == 1)
                check(runtime.waterRoad(sid, page[1], verb, slot + 3, scratch) == 0)
            }
            fun step(axis: Double = 0.0, jump: Boolean = false) {
                check(runtime.worldStepTick(axis, jump, pose, meta) >= 0)
            }
            fun waitTicks(n: Int) = repeat(n) { step() }
            fun cut(x: Int, y: Int) {
                repeat(32) {
                    step()
                    when (val result = runtime.worldWorkMine(sid, meta[0], x, y)) {
                        2 -> Unit
                        3 -> {
                            check(runtime.worldTile(x, y) == 0)
                            return
                        }
                        else -> error("Cut ($x,$y) returned $result")
                    }
                }
                error("Cut ($x,$y) timed out")
            }
            fun reopen(bytes: ByteArray) {
                runner.runOnMainSync { runtime.close() }
                runtime = EidolithNativeRuntime()
                check(runtime.start())
                sid = runtime.worldDecode(bytes)
                check(sid > 0 && bytes.contentEquals(runtime.worldEncode()))
            }
            fun root(stage: Int) {
                // At x37, the last entry of strip 39 is the tree at x36.
                read(39)
                check(page.slice(21..24) == listOf(36, -17, stage, 8))
            }
            fun water(filled: Boolean) {
                val cells = ByteArray(2)
                check(runtime.worldSampleViewport(35, -17, 1, 1, cells, true) == 1)
                check(cells[0].toInt() == if (filled) 8 else 0)
            }
            fun timing(fresh: Boolean) {
                read(PlantingWindow.PAGE)
                val mode = if (fresh) 1 else 0
                val delay = if (fresh) 2025 else 2700
                check(page.slice(0..6) == listOf(0x49524731, mode, 36, -17, 8, 2700, delay)) {
                    "Wickwillow at tick ${meta[0]} · ${page.contentToString()}"
                }
                check(PlantingWindow.read(page) != null)
            }

            fun skyline():IntArray {
                read(HorizonWindow.PAGE)
                val f=page.copyOf()
                check(f[0]==HorizonWindow.MAGIC && f[1]!=0)
                read(SitePage.PAGE)
                check(page[0]==SitePage.MAGIC && page[1] and f[1]==f[24])
                val marks=HorizonWindow().sample(sid,meta[0],kotlin.math.floor(pose[0]).toInt(),0L,page[1]) {
                    f.copyInto(it)
                    true
                }
                check(marks.size==Integer.bitCount(f[1]))
                for(mark in marks) {
                    val i=3+mark.slot*2
                    if(mark.known)check(page[i]==mark.x)
                    else check(page[i]==0 && page[i+1]==0)
                }
                return f
            }
            waitTicks(30)
            val landing=skyline()
            check(landing[1] and 128!=0 && landing[24] and 128==0)
            for (verb in 120..123) grove(verb)
            fun walk(target:Double) {
                var stuck = 0
                for (i in 0 until 780) {
                    val before = pose[0]
                    val dx = target - before
                    val grounded = (meta[2] and 1L) != 0L
                    if (abs(dx) < .03 && grounded) break
                    step((dx / .11).coerceIn(-1.0, 1.0), stuck > 3 && grounded)
                    stuck = if (pose[0] == before) stuck + 1 else 0
                }
                check(abs(pose[0] - target) < .03)
            }
            walk(37.5)
            read(1)
            check(page[15] == 36 && page[16] == -17 && page[19] == 5)
            repeat(page[19]) {
                grove(124)
                waitTicks(15)
            }
            waitTicks(30)
            grove(125)
            cut(34, -16)
            waitTicks(90)
            timing(false)
            cut(35, -17)
            waitTicks(12)
            reopen(checkNotNull(runtime.worldEncode()))
            waitTicks(120)
            water(true)
            timing(true)
            val wet = checkNotNull(runtime.worldEncode())
            val survey = (meta[0] + 2025 + 29) / 30 * 30
            grove(126)
            root(1)
            cut(35, -16)
            waitTicks(12)
            reopen(checkNotNull(runtime.worldEncode()))
            read(1)
            check(page[25] == 0)
            waitTicks((survey - meta[0] - 1).toInt())
            water(false)
            root(1)
            step()
            check(meta[0] == survey)
            root(2)

            // Keep the inlet open. Travel 33 columns and restart one tick
            // before maturity. There must be no passive timber award.
            reopen(wet)
            // The pasture survey is intentionally transient. The basin is
            // already wet, but a fresh 30-tick survey must verify the bank.
            water(true)
            timing(false)
            waitTicks(30)
            timing(true)
            val remoteSurvey=(meta[0]+2025+29)/30*30
            grove(126)
            read(1)
            val before=page[8]
            walk(69.5)
            waitTicks((remoteSurvey-meta[0]-1).toInt())
            val beforeReload=skyline()
            reopen(checkNotNull(runtime.worldEncode()))
            check(skyline().contentEquals(beforeReload))
            val skylineReceipt="HORIZON_JNI_PASS seed=541 landing="+landing[1]+" at69="+beforeReload[1]+" known="+beforeReload[24]
            Log.i("Horizon",skylineReceipt)
            step()
            check(meta[0]==remoteSurvey)
            read(1)
            check(page[8]==before && page[25]==0)
            fun stats(word:Int)=IntArray(28).also {
                check(runtime.waterRoad(sid,word,0,AionView.TAG,it)==0 && AionView.valid(it))
            }
            stats(AionView.word(1,0,20,60))
            val report=stats(1)
            check(report.slice(19..22)==listOf(1,0,1,1)) {
                "Wickwillow at $remoteSurvey · ${report.contentToString()}"
            }
            reopen(checkNotNull(runtime.worldEncode()))
            walk(37.5)
            read(1)
            check(page.slice(15..19)==listOf(36,-17,3,8,5) && page[27]==11)
            repeat(5) { grove(124); waitTicks(15) }
            waitTicks(30)
            grove(125)
            reopen(checkNotNull(runtime.worldEncode()))
            read(1)
            check(page[8]==before+11 && page[25]==1 && 125 !in page.slice(3..6))

            Log.i("Watersign", "AION_GROVE_JNI_PASS seed=541 boards=11 mature=$remoteSurvey x=69")

            // Spend one of the eleven boards the player just harvested.
            // A full close and decode must restore the same one-way lip.
            fun desk()=checkNotNull(BuildWindow.read { n->
                IntArray(28).takeIf { runtime.waterRoad(sid,n,0,RootsPanel.QUERY,it)==0 }
            })
            val site=desk()
            val i=(0 until BuildWindow.W*BuildWindow.H).first { site.status(it,9)==0 }
            val debit=(9 shl 10) or i
            val refund=(10 shl 10) or i
            check(site.stock[6]==before+11)
            fun edit(rev:Int,word:Int)=runtime.waterRoad(sid,rev,BuildWindow.EDIT,word,scratch)
            check(edit(site.revision,debit)==1)
            val deck=checkNotNull(runtime.worldEncode())
            check(edit(site.revision,refund)!=1 && deck.contentEquals(runtime.worldEncode()))
            reopen(deck)
            val old=desk()
            check(old.stock[6]==before+10 && old.status(i,10)==0)
            val bx=old.left+i%BuildWindow.W
            val by=old.top+i/BuildWindow.W
            check(old.capture(bx,by)==9)
            val deckPlan=checkNotNull(BuildPattern.capture("Grove footbridge",1,1){_,_->old.capture(bx,by)})
            val copied=checkNotNull(BuildPattern.parse(deckPlan.share()))
            check(old.preview(old.plan(copied,bx,by)).matched==1)
            check(edit(old.revision,refund)==1)
            val returned=desk()
            check(returned.stock[6]==before+11 && returned.status(i,9)==0)
            check(edit(returned.revision,refund)!=1 && desk().stock[6]==before+11)
            val payment="PLATFORM_JNI_PASS seed=541 debit="+(site.stock[6]-old.stock[6])+
                " refund="+(returned.stock[6]-old.stock[6])+" captured="+old.capture(bx,by)
            Log.i("Timber",payment)

            // Same wet save, this time drain before spending the seed.
            reopen(wet)
            waitTicks(30)
            timing(true)
            cut(35, -16)
            waitTicks(150)
            water(false)
            timing(false)
            Log.i("Watersign", "ROOT_BANK_JNI_PASS seed=541 root=36,-17 dry=2700 wet=2025 mature=$survey")
            return skylineReceipt+"\n"+payment+"\n"+refuge
        } finally {
            runner.runOnMainSync { runtime.close() }
        }
    }
}
