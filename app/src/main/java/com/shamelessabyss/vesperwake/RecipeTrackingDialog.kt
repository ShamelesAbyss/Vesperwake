package com.shamelessabyss.vesperwake

import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import com.shamelessabyss.vesperwake.core.BackpackCatalog

internal fun trackedRecipeLabel(plan:BackpackCatalog.Plan):String=when(plan) {
    BackpackCatalog.Plan.PRESS_STONE->"Press Stone"
    BackpackCatalog.Plan.KINDLE_LUMEN->"Kindle Lumen"
    BackpackCatalog.Plan.MOSSBOUND_PICK->"Mossbound Pick"
}

/** A native picker whose pending selection does not change the tracker. */
internal fun recipeTrackingDialog(
    context:Context,
    current:BackpackCatalog.Plan?,
    owns:(DialogInterface)->Boolean,
    apply:(BackpackCatalog.Plan?)->Unit,
    cancel:()->Unit
):AlertDialog {
    val choices=listOf(null)+BackpackCatalog.Plan.entries
    val labels=choices.map { plan ->
        (plan?.let(::trackedRecipeLabel) ?: "No tracked recipe")+
            if(plan==current) " · Current" else ""
    }.toTypedArray()
    var draftIndex:Int?=null
    return AlertDialog.Builder(context,R.style.VesperFieldworkDialog)
        .setTitle("Recipe tracking")
        .setSingleChoiceItems(labels,choices.indexOf(current)) { origin,index ->
            if(owns(origin) && index in choices.indices) {
                draftIndex=index
                (origin as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).isEnabled=true
            }
        }
        .setNegativeButton("Cancel") { origin,_->if(owns(origin)) cancel() }
        .setPositiveButton("Apply tracking") { origin,_->if(owns(origin)) draftIndex?.let { apply(choices[it]) } }
        .create()
}
