// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.shamelessabyss.vesperwake.core.WorldSlot

/** Transitions occur at the actual work boundaries. The native call has no substage API. */
internal enum class CreationStep(val cue:String) {
    CHECK("Checking the empty slot"),
    FORGE("Shaping the continent and its waterways"),
    VALIDATE("Checking the generated world and its save"),
    WRITE("Writing the new world"),
    REOPEN("Reopening the save to verify it"),
    BIND("Preparing your Hero")
}

internal class CreationProgress(activity:Activity,slot:WorldSlot,plan:ExpeditionPlan) {
    val permit=CreationPermit()
    private val density=activity.resources.displayMetrics.density
    private fun dp(value:Int)=(value*density+.5f).toInt()
    private val sequence=TextView(activity).apply {
        setTextColor(FieldworkSkin.seaGlass)
        textSize=14f
        setPadding(0,0,0,dp(8))
    }
    private val phase=TextView(activity).apply {
        setTextColor(FieldworkSkin.title)
        textSize=17f
        accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        val seal=MenuSeal(1).apply { setBounds(0,0,dp(28),dp(28)) }
        setCompoundDrawablesRelative(seal,null,null,null)
        compoundDrawablePadding=dp(12)
    }
    private val indicator=ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal).apply {
        max=CreationStep.entries.size
        progressTintList=ColorStateList.valueOf(FieldworkSkin.amber)
        progressBackgroundTintList=ColorStateList.valueOf(0xff453355.toInt())
        importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val cancel=android.widget.Button(activity).apply {
        text="Cancel creation"
        setTextColor(FieldworkSkin.seaGlass)
        setBackgroundColor(0xff38284c.toInt())
        isAllCaps=false
        minHeight=dp(48)
        setOnClickListener {
            if(permit.cancel()){
                isEnabled=false
                phase.text="Closing the unsaved world…"
            } else visibility=View.GONE
        }
    }
    private val panel=LinearLayout(activity).apply {
        orientation=LinearLayout.VERTICAL
        setPadding(dp(22),dp(12),dp(22),dp(24))
        ForgeReader.current(plan)?.let { sample ->
            addView(ForgeBackdrop(activity).apply {
                show(sample, android.animation.ValueAnimator.areAnimatorsEnabled() && !ControlStore(activity).read().reduceWeatherMotion)
            },LinearLayout.LayoutParams(-1,-2))
        }
        addView(sequence)
        addView(phase)
        addView(indicator,LinearLayout.LayoutParams(-1,dp(24)))
        addView(TextView(activity).apply {
            text="Seed "+plan.seed
            setTextColor(FieldworkSkin.dim)
            setPadding(0,0,0,dp(10))
        })
        addView(cancel,LinearLayout.LayoutParams(-1,-2))
    }
    val dialog: AlertDialog = FieldworkSkin.builder(activity)
        .setTitle("Creating "+plan.name.ifBlank { slot.displayName })
        .setView(ScrollView(activity).apply { addView(panel) })
        .setCancelable(false).create()

    init { showStep(CreationStep.CHECK) }

    fun showStep(step:CreationStep) {
        if(permit.cancelled)return
        if(!permit.available)cancel.visibility=View.GONE
        sequence.text=sequence.resources.getString(R.string.forge_stage,step.ordinal+1,CreationStep.entries.size)
        indicator.progress=step.ordinal
        phase.text=step.cue
    }
}
