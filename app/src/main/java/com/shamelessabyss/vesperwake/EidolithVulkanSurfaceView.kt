// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.view.SurfaceHolder
import android.view.SurfaceView

/**
 * Android SurfaceView hosting the LUMEN Direct Vulkan production terrain renderer.
 * Attaches/resizes/detaches ANativeWindow directly onto the single session EidolithNativeRuntime.
 * Transparent UI/HUD overlays sit above this view in the root FrameLayout.
 */
internal class EidolithVulkanSurfaceView(
    context: Context,
    private val runtime: EidolithNativeRuntime,
    private val onSurfaceState: (attached: Boolean) -> Unit = {},
) : SurfaceView(context), SurfaceHolder.Callback {

    init {
        holder.addCallback(this)
    }

    val isVulkanActive: Boolean get() = runtime.isVulkanActive

    override fun surfaceCreated(holder: SurfaceHolder) {
        val frame = holder.surfaceFrame
        val w = frame.width().takeIf { it > 0 } ?: width.coerceAtLeast(1)
        val h = frame.height().takeIf { it > 0 } ?: height.coerceAtLeast(1)
        val ok = runtime.attachSurface(holder.surface, w, h)
        onSurfaceState(ok)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        val ok = if (runtime.isVulkanActive) {
            runtime.resizeSurface(width, height)
        } else {
            runtime.attachSurface(holder.surface, width, height)
        }
        onSurfaceState(ok)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        onSurfaceState(false)
        runtime.detachSurface()
    }
}
