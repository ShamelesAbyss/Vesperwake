// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout

/** Stock route returns null. No UI implementation or candidate strings in its source set. */
internal interface EidolithOwnerPreviewEntry {
    fun addAffordance(panel:LinearLayout,root:FrameLayout,menu:View,canStart:()->Boolean)
    fun stop():Boolean
}

internal interface EidolithOwnerPreviewPlayfield {
    val view:View
    fun begin():Boolean
    fun observedEdit():Boolean
    fun close()
}
