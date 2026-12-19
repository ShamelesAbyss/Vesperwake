// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake
import android.widget.FrameLayout
import com.shamelessabyss.vesperwake.core.EidolithLiveSceneSource
import com.shamelessabyss.vesperwake.core.EidolithQaEditWitness
internal interface EidolithStrictOwnerHandle {
    val source:EidolithLiveSceneSource
    fun install(world:FrameLayout,status:FrameLayout,viewport:()->Long?)
    fun resume()
    fun isObservedViewport(viewport:Long):Boolean
    fun isObservedTarget(viewport:Long,target:EidolithQaEditWitness.Target):Boolean
    fun copyReport()
    fun shareReport()
    fun pause()
    fun close()
}
