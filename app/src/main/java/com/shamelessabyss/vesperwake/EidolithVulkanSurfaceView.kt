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

    private var created = false
    private var attached = false

    override fun surfaceCreated(holder: SurfaceHolder) {
        // The initial surfaceChanged always follows creation with actual buffer
        // dimensions. Avoid a provisional swapchain followed by an immediate
        // retirement while the first frame is still being recorded.
        created = true
        attached = false
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (!created || width <= 0 || height <= 0) return
        attached = if (attached && runtime.isVulkanActive) {
            runtime.resizeSurface(width, height)
        } else {
            runtime.attachSurface(holder.surface, width, height)
        }
        onSurfaceState(attached)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        created = false
        attached = false
        onSurfaceState(false)
        runtime.detachSurface()
    }
}
