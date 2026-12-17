package com.shamelessabyss.vesperwake

import android.graphics.Canvas

/**
 * Synchronous borrowed-frame submission. The game keeps ownership of gameplay state and
 * draw sequencing; this adapter never retains a Canvas/Frame or allocates from submit().
 * Native labs are not eligible here. They'll need their own verified presentation contract
 * before they can replace this backend, not just an available Android Vulkan feature flag.
 */
internal class EidolithCanvasFrames<Frame : Any>(private val paint: (Canvas, Frame) -> Unit) {
    fun submit(canvas: Canvas, frame: Frame) = paint(canvas, frame)
}
