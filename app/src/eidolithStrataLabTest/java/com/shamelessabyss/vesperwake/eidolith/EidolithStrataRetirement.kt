// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Instrumentation
import android.content.Intent
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import android.view.ViewGroup
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Exercise a real TextureView detach while the worker still owns its session. */
internal object EidolithStrataRetirement {
    fun verify(instrumentation: Instrumentation, shader: ByteArray, render: (Int, Int, Surface) -> ByteArray) {
        fun launch() = instrumentation.startActivitySync(Intent(instrumentation.targetContext,
            EidolithStrataFixtureActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            as EidolithStrataFixtureActivity
        fun paneOf(activity: EidolithStrataFixtureActivity): TextureView {
            val contents = activity.findViewById<ViewGroup>(android.R.id.content)
            return (contents.getChildAt(0) as ViewGroup).getChildAt(1) as TextureView
        }
        fun closeAndReject() {
            EidolithStrataPresentation.closeSession()
            val proof = ByteArray(4096) { 0x5a }
            check(EidolithStrataPresentation.presentSession(proof,
                ByteBuffer.allocateDirect(16), -9, 101) == "Unavailable: no session on worker")
            check(proof.all { it == 0x5a.toByte() })
        }
        fun await(latch: CountDownLatch, reason: String, seconds: Long = 20) {
            check(latch.await(seconds, TimeUnit.SECONDS)) { reason }
        }

        val old = launch()
        val submitted = CountDownLatch(1)
        val unblock = CountDownLatch(1)
        val cancelled = CountDownLatch(1)
        val retired = CountDownLatch(1)
        val closes = AtomicInteger()
        val oldAttempts = AtomicInteger()
        val oldTexture = AtomicReference<SurfaceTexture>()
        val cancellationError = AtomicReference<Throwable?>()
        val closeError = AtomicReference<Throwable?>()
        try {
            instrumentation.runOnMainSync {
                old.begin({ pane, step, surface ->
                    if (pane == 1) {
                        check(step == 0 && oldAttempts.incrementAndGet() == 1)
                        check(EidolithStrataPresentation.openSession(surface, shader) == "Vulkan session ready")
                    }
                    val proof = render(pane, step, surface)
                    if (pane == 1) {
                        submitted.countDown()
                        await(unblock, "UI did not detach leased texture", 30)
                    }
                    proof
                }, { pane ->
                    if (pane == 1) {
                        try {
                            val texture = oldTexture.get()
                            if (texture != null) check(!texture.isReleased) { "Texture released before native close" }
                            closeAndReject()
                            if (texture != null) check(!texture.isReleased) { "Native close released framework texture" }
                            check(closes.incrementAndGet() == 1)
                        } catch (failure: Throwable) {
                            closeError.set(failure)
                            throw failure
                        } finally {
                            retired.countDown()
                        }
                    }
                }) { outcome ->
                    cancellationError.set(outcome.exceptionOrNull())
                    cancelled.countDown()
                }
            }
            await(submitted, "First frame was not submitted before detach")
            instrumentation.runOnMainSync {
                val pane = paneOf(old)
                val leased = checkNotNull(pane.surfaceTexture)
                oldTexture.set(leased)
                (pane.parent as ViewGroup).removeView(pane)
                check(!pane.isAttachedToWindow)
                check(!leased.isReleased) { "Framework released a leased texture" }
                check(closes.get() == 0) { "Native session closed out of worker order" }
            }
            await(cancelled, "Detached texture did not cancel pending frame", 10)
            val cancelledBy = cancellationError.get()
            check(cancelledBy is EidolithStrataFixtureActivity.SurfaceRetired && cancelledBy.pane == 1) {
                "Unexpected cancellation: $cancelledBy"
            }
            unblock.countDown()
            await(retired, "Old Vulkan worker did not retire", 10)
            closeError.get()?.let { throw it }
            check(closes.get() == 1 && oldAttempts.get() == 1)
            val leased = checkNotNull(oldTexture.get())
            val releaseDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (!leased.isReleased && System.nanoTime() < releaseDeadline) {
                instrumentation.waitForIdleSync()
                Thread.sleep(10)
            }
            check(leased.isReleased) { "Detached SurfaceTexture was never released" }
        } finally {
            unblock.countDown()
            instrumentation.runOnMainSync { old.finish() }
        }

        val fresh = launch()
        val done = CountDownLatch(1)
        val reopened = AtomicInteger()
        var outcome: Result<List<EidolithStrataFixtureActivity.Observation>>? = null
        try {
            instrumentation.runOnMainSync {
                fresh.begin({ pane, step, surface ->
                    if (pane == 1 && step == 0) {
                        val ready = EidolithStrataPresentation.openSession(surface, shader)
                        check(ready == "Vulkan session ready") { ready }
                        reopened.incrementAndGet()
                    }
                    render(pane, step, surface)
                }, { pane ->
                    if (pane == 1 && reopened.get() > 0) closeAndReject()
                }) { result -> outcome = result; done.countDown() }
            }
            await(done, "Fresh TextureView did not complete Vulkan route", 30)
            val observed = checkNotNull(outcome).getOrThrow()
            check(reopened.get() == 1)
            check(observed.map { it.pane to it.step } == listOf(0 to 0) + (0..4).map { 1 to it })
            instrumentation.runOnMainSync {
                val texture = checkNotNull(paneOf(fresh).surfaceTexture)
                check(texture !== oldTexture.get() && !texture.isReleased)
            }
        } finally {
            instrumentation.runOnMainSync { fresh.finish() }
        }
    }
}
