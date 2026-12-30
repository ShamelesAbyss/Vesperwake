// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import com.shamelessabyss.vesperwake.core.SlotDirectory
import com.shamelessabyss.vesperwake.core.WorldCreationStatus
import com.shamelessabyss.vesperwake.core.WorldSlot
import java.io.DataInputStream
import java.util.UUID

/** Exercise the production JNI and both sides of the custom save boundary.
 * No edits, platform hooks, hero assignments or changes to a player's slot. */
internal object ForgeJourney {
    fun verify(runner:android.app.Instrumentation, arrived:((ByteArray)->Unit)?=null):String {
        ForgeChoiceChecks.verify()
        ForgeVistaChecks.verify()
        val permit=CreationPermit()
        check(permit.claim() && !permit.cancel() && !permit.claim())
        if(!BuildConfig.EIDOLITH_NATIVE)return ""
        val rt=EidolithNativeRuntime()
        try {
            check(rt.start())
            val world=UUID(234,891)
            val hero=UUID(983,254)
            val config=ForgeSpec.presets[3].values
            check(rt.forgePreview(142,2,IntArray(23))==null)
            check(rt.forgeCreate(142,world,2,1,null,IntArray(24){4})==null)
            check(rt.forgeCreate(142,world,2,1,world,config)==null)
            val pages=mutableSetOf<List<Int>>()
            for(index in listOf(0,3,4,5)) {
                val settings=ForgeSpec.presets[index].values
                val raw=checkNotNull(rt.forgePreview(142,2,settings))
                val vista=checkNotNull(ForgeReader.decode(142,raw))
                check(pages.add(raw.toList()))
                val points=ForgeSurvey.from(ForgeSpec.presets[index].name,vista)
                val expected=when(index) {
                    0 -> listOf(8,41,136,153)
                    3 -> listOf(9,56,118,152)
                    4 -> listOf(8,41,128,173)
                    else -> listOf(8,41,136,557)
                }
                check(points.values.take(4)==expected) { "Seed 142 style $index measured ${points.values}" }
                check(vista.width==4096 && vista.height==1024)
                val oath=hero.takeIf { index==3 }
                // Return from another draft via a serialized comparison. Rebuild
                // all 160 columns, then create the world with the recalled plan.
                val layer=if(index%2==0)VistaLayer.DEPTHS else VistaLayer.CLIMATE
                val point=VistaPoint(layer,if(index==0)0 else 159)
                val code=ForgeSpec.share(142,2,2,settings)
                val pin=checkNotNull(ForgePin.capture(code,point,points))
                val restored=checkNotNull(ForgePin.decode(pin.encode()))
                val draft=ForgeChoice(-73,null).apply { size=0; difficulty=0; classic=true }
                val seed=checkNotNull(draft.recall(restored.code)).toLong()
                check(!draft.oath && !draft.classic && seed==142L && draft.size==2 && draft.difficulty==2)
                check(restored.point==point && restored.values==points.values)
                check(raw.contentEquals(rt.forgePreview(seed,draft.size,draft.values)))
                // The oath, if any, is a separate decision after recall.
                val encoded=checkNotNull(rt.forgeCreate(seed,world,draft.size,draft.difficulty,oath,draft.values))
                check(HeroIdentity.binding(DataInputStream(encoded.inputStream()))=="continental/5/$world/142/2")
                if(index==0) check(encoded.contentEquals(rt.createWatershed(142,world,2,2,null,unified=true)))
                else check(encoded[33].toInt()=='F'.code)
                val sid=rt.worldDecode(encoded)
                check(sid>0 && encoded.contentEquals(rt.worldEncode()))
                val page=IntArray(28)
                check(rt.waterRoad(sid,31,0,RootsPanel.QUERY,page)==0)
                val bound=HeroOath.read(page)
                check(bound?.hero==oath && (oath==null || bound?.world==world))
                vista.columns.forEachIndexed { i,c ->
                    val x=(2*i+1)*vista.width/320-vista.width/2
                    check(checkNotNull(rt.worldElevation(x))+vista.sea-8==c.surface)
                }
                val pose=DoubleArray(3)
                val meta=LongArray(3)
                repeat(5){ check(rt.worldStepTick(.75,false,pose,meta)>=0) }
                val beforeReading=checkNotNull(rt.worldEncode())
                check(rt.waterRoad(sid,FieldReading.PAGE,0,RootsPanel.QUERY,page)==0)
                checkNotNull(FieldReading.read(page))
                check(page[1]==1 && page[8] in 0..4)
                check(beforeReading.contentEquals(rt.worldEncode()))
                val moved=checkNotNull(rt.worldEncode())
                val resumed=rt.worldDecode(moved)
                check(resumed>0 && moved.contentEquals(rt.worldEncode()))
                check(rt.waterRoad(resumed,FieldReading.PAGE,0,RootsPanel.QUERY,page)==0)
                check(page.all { it==0 })
            }
            terrainAndPasture(rt)
            val firstHunts=ConvergenceJourney.verify(runner,rt,arrived)
            return firstHunts+"\n"+LanternHouseJourney.verify(rt)+"\n"+MinnowJourney.verify(rt)+"\n"+BankwatchJourney.verify(rt)
        } finally {
            runner.runOnMainSync { rt.close() }
        }
        android.util.Log.i("WorldForge","FORGE_JNI_PASS 4 worlds 640 elevations hard and sworn reopen")
    }
    private fun terrainAndPasture(rt:EidolithNativeRuntime) {
        val pose=DoubleArray(3)
        val meta=LongArray(3)
        fun start(seed:Long):Long {
            val save=checkNotNull(rt.forgeCreate(seed,UUID(87,7),0,1,null,IntArray(24)))
            return rt.worldDecode(save).also { check(it>0) }
        }
        fun page(id:Long,number:Int)=IntArray(28).also {
            check(rt.waterRoad(id,number,0,RootsPanel.QUERY,it)==0)
        }
        fun tick()=rt.worldStepTick(0.0,false,pose,meta).also { check(it>=0) }
        val soil=start(142)
        fun aion(word:Int)=IntArray(28).also {
            check(rt.waterRoad(soil,word,0,AionView.TAG,it)==0)
        }
        val untampered=checkNotNull(rt.worldEncode())
        for(profile in 0..3) {
            val a=aion(AionView.word(profile,0,30,120))
            check(AionView.valid(a) && a[2]==profile && a[6]==profile)
            check(AionView.Choices(profile,3,3,3,true).limit(a).stars==listOf(24,48,72,85)[profile])
        }
        val resized=aion((1 shl 30) or (1482 shl 15) or 1536)
        check(resized[9]==1482 && resized[10]==1536)
        val pressure=aion(AionView.word(3,4,100,120))
        check(pressure[3]==5 && pressure[5]==0 && pressure[6]==0)
        check(untampered.contentEquals(rt.worldEncode()))
        repeat(30){ tick() }
        val observed=aion(1)
        check(AionView.valid(observed) && observed[12]>0 && observed[17]==0 && observed[18]==0)
        check(AionView.describe(observed).contains("Oracle"))
        check(AionView.export(observed).getInt("step_samples")==observed[12])
        val batch=LumenQuadBatch()
        for(n in listOf(24,48,72,85,24,24)) {
            batch.starLimit=n
            val before=batch.count
            batch.stars(400,600,1f,1f)
            check(batch.count-before==n+2*((n+12)/13))
        }
        val pasture=page(soil,FieldReading.PAGE)
        check(pasture[9]==11 && pasture[10]==11) { "Soil survey ${pasture.toList()}" }
        check(checkNotNull(FieldReading.read(pasture)).pasture!=null)
        val example=pasture.clone().also { intArrayOf(2,26,5,1,60,1,4,1,940).copyInto(it,19) }
        val track=checkNotNull(FieldReading.read(example)?.forage)
        check("Banner deer" in track.title && "west" in track.trail && "0.940" in track.trace)
        check(FieldReading.read(example.clone().also { it[24]=0 })==null)
        check(FieldReading.read(example.clone().also { it[20]=73 })==null)
        check(FieldReading.read(example.clone().also { it[19]=0 })==null)
        check(FieldReading.read(example.clone().also { it[22]=3 })==null)
        val firstChoice=page(soil,FieldReading.PAGE)
        for(i in 1..180){
            if(firstChoice[19]>0)break
            tick()
            page(soil,FieldReading.PAGE).copyInto(firstChoice)
        }
        checkNotNull(FieldReading.read(firstChoice)?.forage)
        val kept=checkNotNull(rt.worldEncode())
        val reset=rt.worldDecode(kept)
        check(reset>0 && kept.contentEquals(rt.worldEncode()))
        check(page(reset,FieldReading.PAGE).all { it==0 })
        check(FieldReading.read(pasture.clone().also { it[10]=12 })==null)
        check(FieldReading.read(pasture.clone().also { it[14]=-1 })==null)
        val cave=start(101)
        fun settle(){
            repeat(120) { if(tick() and 4 != 0)return }
            error("No solid footing")
        }
        fun view(w:Int,h:Int) {
            val left=kotlin.math.floor(pose[0]).toInt()-w/2
            val top=kotlin.math.floor(pose[1]).toInt()-h/2
            check(rt.worldSampleViewport(left,top,w,h,ByteArray(2*w*h),true)==w*h)
            val idle=page(cave,97)
            val report=page(cave,FieldReading.PAGE)
            checkNotNull(FieldReading.read(report))
            check(idle.slice(3..7)==report.slice(14..18))
        }
        settle()
        view(32,33)
        view(52,54)
        var event=0L
        repeat(12) {
            val x=kotlin.math.floor(pose[0]).toInt()
            val y=Math.round(pose[1]+0.72).toInt()
            for(attempt in 1..360){
                tick()
                when(val result=rt.worldWorkMine(cave,++event,x,y)){
                    2->continue
                    3->break
                    else->error("Mine ($x,$y) returned $result")
                }
            }
            check(rt.worldTile(x,y)==0)
            settle()
            view(52,54)
        }
        val saved=checkNotNull(rt.worldEncode())
        view(51,52)
        val counts=page(cave,FieldReading.PAGE).slice(14..18)
        check(counts[2] in 0..1 && counts==listOf(3-counts[2],counts[2],counts[2],12,0)) {
            "Rebuild and pan totals $counts"
        }
        check(saved.contentEquals(rt.worldEncode()))
        android.util.Log.i("WorldForge","NOOSPHERE_JNI_PASS soil=11/11 terrain=$counts")
    }

    // Instrumentation observes the actual detached pass before allowing a
    // write. There is no test delay or special hook in the production UI.
    fun cancellation(host:Activity,runner:android.app.Instrumentation,capture:(String)->Unit) {
        if(!BuildConfig.EIDOLITH_NATIVE)return
        val plan=ExpeditionPlan("142",2,1,null,false,true,true,name="Stillwater",forge=ForgeSpec.presets[3].values)
        val root=java.nio.file.Files.createTempDirectory(host.cacheDir.toPath(),"forge-cancel")
        val dir=SlotDirectory(root)
        val stages=mutableListOf<CreationStep>()
        val ready=java.util.concurrent.CountDownLatch(1)
        lateinit var reader:ForgeReader
        lateinit var progress:CreationProgress
        runner.runOnMainSync {
            reader=ForgeReader()
            reader.request(142,2,plan.forge) { ready.countDown() }
        }
        try {
            check(ready.await(30,java.util.concurrent.TimeUnit.SECONDS) && ForgeReader.current(plan)!=null)
            runner.runOnMainSync {
                progress=CreationProgress(host,WorldSlot.TWO,plan)
                progress.dialog.show()
                FieldworkSkin.decorateShown(progress.dialog,styleList=true)
            }
            val permit=progress.permit
            try {
                val receipt=plan.commit(host,dir,WorldSlot.TWO,permit) { step ->
                    stages+=step
                    runner.runOnMainSync { progress.showStep(step) }
                    if(step==CreationStep.VALIDATE) {
                        val rendered=java.util.concurrent.CountDownLatch(1)
                        runner.runOnMainSync {
                            val view=progress.dialog.window!!.decorView
                            view.postOnAnimation { view.postOnAnimation { rendered.countDown() } }
                        }
                        check(rendered.await(5,java.util.concurrent.TimeUnit.SECONDS))
                        capture("create-forge-validation.png")
                        runner.runOnMainSync {
                            val labels=ArrayList<android.view.View>()
                            progress.dialog.window!!.decorView.findViewsWithText(labels,"Cancel creation",
                                android.view.View.FIND_VIEWS_WITH_TEXT)
                            check(labels.single().performClick())
                        }
                        check(permit.cancelled)
                    }
                }
                check(receipt.status==WorldCreationStatus.NOT_CREATED && dir.files(WorldSlot.TWO).vacant)
                check(permit.cancelled && !permit.claim() &&
                    stages==listOf(CreationStep.CHECK,CreationStep.FORGE,CreationStep.VALIDATE))
            } finally {
                runner.runOnMainSync { progress.dialog.dismiss() }
            }
        } finally {
            runner.runOnMainSync { reader.close() }
            root.toFile().delete()
        }
    }
}
