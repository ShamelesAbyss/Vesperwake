// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.app.Activity
import com.shamelessabyss.vesperwake.core.WorldSlot

@Suppress("UNUSED_PARAMETER")
internal object EidolithCandidateProvider {
    fun strictQaAvailable(packageName:String)=false
    fun strictOwner(activity:android.app.Activity,mode:String?):EidolithStrictOwnerHandle?=null

    fun ownerPreview(activity:Activity):EidolithOwnerPreviewEntry?=null
    fun backgroundOwnerConsent()=Unit
    fun active(packageName:String)=false
    fun openOwnerEditObserver(context:Context,slot:WorldSlot,ordinal:Long,
                              transient:EidolithTransientOwnerField):EidolithOwnerEditObserver? {
        return null
    }

    fun bind(context:Context,slot:WorldSlot):EidolithFieldChunkBinding?=null
}
