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
    fun verify(runner:android.app.Instrumentation) {
        ForgeChoiceChecks.verify()
        ForgeVistaChecks.verify()
        val permit=CreationPermit()
        check(permit.claim() && !permit.cancel() && !permit.claim())
        if(!BuildConfig.EIDOLITH_NATIVE)return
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
                val encoded=checkNotNull(rt.forgeCreate(142,world,2,2,oath,settings))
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
        } finally {
            runner.runOnMainSync { rt.close() }
        }
        android.util.Log.i("WorldForge","FORGE_JNI_PASS 4 worlds 640 elevations hard and sworn reopen")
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
