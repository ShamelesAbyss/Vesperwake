// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.os.Build
import com.shamelessabyss.vesperwake.core.WorldSlot
import com.shamelessabyss.vesperwake.eidolith.EidolithFieldNativeEndpoint
import java.util.concurrent.atomic.AtomicInteger

/** Ordinary menu and private package data; no diagnostic launcher or global fixture factory. */
internal object EidolithCandidateProvider {
    private const val PACKAGE="com.shamelessabyss.vesperwake.preview.eidolithcandidate"
    private val processBudget=AtomicInteger(48)
    fun active(packageName:String)=BuildConfig.DEBUG && packageName==PACKAGE
    fun admits(debug:Boolean,packageName:String,sdk:Int,slot:WorldSlot):Boolean =
        debug && packageName==PACKAGE && sdk>=29 && slot!=WorldSlot.LEGACY

    fun bind(context:Context,slot:WorldSlot):EidolithFieldChunkBinding? {
        if(!admits(BuildConfig.DEBUG,context.packageName,Build.VERSION.SDK_INT,slot)) return null
        // Worker opens Vulkan only after the Field offers visible, foreground, playable data.
        val native=EidolithFieldNativeEndpoint(context,artEpoch=1,candidateProcessBudget=processBudget)
        return EidolithFieldChunkBinding(native,admitsSeed={ true },ownedEndpoint=native)
    }
}
