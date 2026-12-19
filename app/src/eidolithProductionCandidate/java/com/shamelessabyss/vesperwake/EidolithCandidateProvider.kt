// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.app.Activity
import android.os.Build
import android.os.Looper
import com.shamelessabyss.vesperwake.core.WorldSlot
import com.shamelessabyss.vesperwake.eidolith.EidolithFieldNativeEndpoint
import java.util.concurrent.atomic.AtomicInteger

/** Ordinary menu and private package data; no diagnostic launcher or global fixture factory. */
internal object EidolithCandidateProvider {
    fun strictQaAvailable(packageName:String)=BuildConfig.EIDOLITH_STRICT_DUAL_QA && active(packageName) && Build.VERSION.SDK_INT>=29
    fun strictOwner(activity:Activity,mode:String?):EidolithStrictOwnerHandle? =
        if(strictQaAvailable(activity.packageName) && (mode=="direct" || mode=="force_angle"))
            EidolithStrictQaHost(activity,mode=="force_angle",
                requireExpedition=EidolithFoldStore.isExpeditionCandidate(BuildConfig.DEBUG,activity.packageName)) else null

    private const val PACKAGE="com.shamelessabyss.vesperwake.preview.eidolithcandidate"
    fun ownerPreview(activity:Activity):EidolithOwnerPreviewEntry? =
        if(admits(BuildConfig.DEBUG,activity.packageName,Build.VERSION.SDK_INT,WorldSlot.TWO))
            EidolithCandidatePreviewEntry(activity) else null
    fun createOwnerPreviewPlayfield(context:Context,slot:WorldSlot,session:EidolithTransientOwnerField):
        EidolithOwnerPreviewPlayfield? {
        requireMain()
        return if(admits(BuildConfig.DEBUG,context.packageName,Build.VERSION.SDK_INT,slot) &&
            consentGate.owns(session)) newTransientOwnerPreviewField(context,slot,session) else null
    }
    private val consentGate=EidolithOwnerConsentGate()
    private fun requireMain()=check(Looper.myLooper()==Looper.getMainLooper())
    fun showOwnerConsent(context:Context,slot:WorldSlot):EidolithOwnerConsentGate.Offer? {
        requireMain()
        return consentGate.show(admits(BuildConfig.DEBUG,context.packageName,Build.VERSION.SDK_INT,slot))
    }
    fun approveOwnerConsent(offer:EidolithOwnerConsentGate.Offer,positive:Boolean,foreground:Boolean):
        EidolithTransientOwnerField? {
        requireMain()
        return consentGate.approve(offer,positive,foreground)
    }
    fun dismissOwnerConsent(offer:EidolithOwnerConsentGate.Offer) {
        requireMain()
        consentGate.dismiss(offer)
    }
    fun backgroundOwnerConsent() {
        requireMain()
        consentGate.background()
    }
    private val processBudget=AtomicInteger(48)
    fun active(packageName:String)=EidolithFoldStore.isCandidate(BuildConfig.DEBUG,packageName)
    fun admits(debug:Boolean,packageName:String,sdk:Int,slot:WorldSlot):Boolean =
        !BuildConfig.EIDOLITH_STRICT_DUAL_QA && debug && packageName==PACKAGE && sdk>=29 && slot!=WorldSlot.LEGACY

    fun openOwnerEditObserver(context:Context,slot:WorldSlot,ordinal:Long,
                              transient:EidolithTransientOwnerField):EidolithOwnerEditObserver? {
        requireMain()
        if (!admits(BuildConfig.DEBUG,context.packageName,Build.VERSION.SDK_INT,slot) ||
            !consentGate.owns(transient)) return null
        return EidolithOwnerNativeEditReceipt.begin(ordinal,8L,explicitConsent=true,disposableOnly=true)
    }

    fun bind(context:Context,slot:WorldSlot):EidolithFieldChunkBinding? {
        if(!admits(BuildConfig.DEBUG,context.packageName,Build.VERSION.SDK_INT,slot)) return null
        // Worker opens Vulkan only after the Field offers visible, foreground, playable data.
        val native=EidolithFieldNativeEndpoint(context,artEpoch=1,candidateProcessBudget=processBudget)
        return EidolithFieldChunkBinding(native,admitsSeed={ true },ownedEndpoint=native,
            visibleTargetCapacity=EidolithFieldNativeEndpoint.MAX_RESIDENTS)
    }
}
