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
    cancel:()->Unit,
    related:List<BackpackCatalog.Plan>?=null
):AlertDialog {
    val choices:List<BackpackCatalog.Plan?> = if(related==null) listOf(null)+BackpackCatalog.Plan.entries
        else BackpackCatalog.Plan.entries.filter { it in related }
    val labels=choices.map { plan ->
        (plan?.let(::trackedRecipeLabel) ?: "No tracked recipe")+
            if(plan==current) " · Current" else ""
    }.toTypedArray()
    var draftIndex:Int?=null
    val builder=AlertDialog.Builder(context,R.style.VesperFieldworkDialog)
    return builder
        .setTitle(if(related==null) "Recipe tracking" else "Related recipes")
        .setSingleChoiceItems(fieldworkChoiceRows(builder.context,labels),choices.indexOf(current)) { origin,index ->
            if(owns(origin) && index in choices.indices) {
                draftIndex=index
                (origin as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).isEnabled=true
            }
        }
        .setNegativeButton(if(related==null) "Cancel" else "Back to material") { origin,_->if(owns(origin)) cancel() }
        .setPositiveButton(if(related==null) "Apply tracking" else "Track recipe") { origin,_->if(owns(origin)) draftIndex?.let { apply(choices[it]) } }
        .create().apply { if(related!=null) setCanceledOnTouchOutside(false) }
}
