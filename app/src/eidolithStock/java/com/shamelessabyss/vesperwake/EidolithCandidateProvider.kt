// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import com.shamelessabyss.vesperwake.core.WorldSlot

@Suppress("UNUSED_PARAMETER")
internal object EidolithCandidateProvider {
    fun active(packageName:String)=false
    fun bind(context:Context,slot:WorldSlot):EidolithFieldChunkBinding?=null
}
