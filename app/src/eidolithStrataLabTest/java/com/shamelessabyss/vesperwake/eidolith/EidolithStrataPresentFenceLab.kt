// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Instrumentation
import android.content.Intent
import android.view.Surface
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** One externally visible buffer, followed by explicit render and present fence retirement. */
internal object EidolithStrataPresentFenceLab {
    private class ExtensionAbsent(message:String):IllegalStateException(message)
    private const val ACCEPTED="WSI fenced frame queued; retirement pending"
    private const val UNSTABLE="Unavailable: unstable fenced surface"

    fun verify(test:Instrumentation):String {
        val fixture=test.startActivitySync(Intent(test.targetContext,EidolithStrataFixtureActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as EidolithStrataFixtureActivity
        val done=CountDownLatch(1)
        var finished:Result<List<EidolithStrataFixtureActivity.Observation>>?=null
        var ownsFence=false // Read and changed only by fixture render/dispose worker.
        var retirementProved=false // Published by fixture completion before latch release.
        try {
            test.runOnMainSync {
                fixture.beginObservationSeries(1,{ pane,step,surface ->
                    check(pane==1 && step==0)
                    System.loadLibrary("vesper_wsi")
                    val result=nativeBegin(surface)
                    ownsFence=result==ACCEPTED || result==UNSTABLE
                    if(result.startsWith("Unsupported: WSI present-fence ")) throw ExtensionAbsent(result)
                    check(result==ACCEPTED) { result }
                },{
                    if(ownsFence) {
                        var result=nativePollClose()
                        repeat(7) {
                            if(result=="WSI fenced retirement pending") {
                                // Same serialized fixture worker; not a Vulkan wait and not UI.
                                Thread.sleep(4)
                                result=nativePollClose()
                            }
                        }
                        check(result=="WSI fenced retirement proved") { result }
                        retirementProved=true
                    }
                },completed={ outcome -> finished=outcome; done.countDown() })
            }
            check(done.await(30,TimeUnit.SECONDS)) { "Fenced WSI observation or retirement did not complete" }
            val result=checkNotNull(finished)
            val cause=result.exceptionOrNull()
            if(cause is ExtensionAbsent) return "EIDOLITH_WSI_RETIREMENT_UNSUPPORTED: ${cause.message}"
            check(result.getOrThrow().map { it.pane to it.step }==listOf(1 to 0))
            check(retirementProved) { "No proven Vulkan presentation retirement" }
            return "EIDOLITH_WSI_RETIREMENT_LAB_PASS: one visible texture; distinct render and present fences; exact retirement"
        } finally {
            test.runOnMainSync { fixture.finish() }
        }
    }

    @JvmStatic private external fun nativeBegin(surface:Surface):String
    @JvmStatic private external fun nativePollClose():String
}
