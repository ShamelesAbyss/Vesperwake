// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake
import android.widget.FrameLayout
import com.shamelessabyss.vesperwake.core.EidolithLiveSceneSource
internal interface EidolithStrictOwnerHandle {
    val source:EidolithLiveSceneSource
    fun install(world:FrameLayout,status:FrameLayout,viewport:()->Long?)
    fun resume()
    fun pause()
    fun close()
}
