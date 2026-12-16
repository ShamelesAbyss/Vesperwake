package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.CraftDenial
import com.shamelessabyss.vesperwake.core.CraftResult

/** One bounded display record for a processed request. Never used as inventory or saved. */
internal data class WorkshopReceipt(val title:String,val details:String,val announcement:String,val crafted:Boolean)

internal fun workshopReceipt(plan:BackpackCatalog.Plan,result:CraftResult?,formula:BackpackCatalog.Formula?):WorkshopReceipt {
    val name=trackedRecipeLabel(plan)
    if(result is CraftResult.Crafted) {
        check(result.plan==plan && formula?.plan==plan)
        val committed=checkNotNull(formula)
        fun title(name:String)=name.lowercase().replaceFirstChar{it.uppercase()}
        val spent=committed.ingredients.joinToString(", ") { "${it.required*result.amount} ${title(it.tile.name)}" }
        val output=committed.outputTile
        val made=if(output!=null) "${committed.outputQuantity*result.amount} ${title(output.name)}" else name
        val recycled=committed.ingredients.firstOrNull { it.tile==output }?.required ?: 0
        val net=if(output!=null && recycled>0)
            "\nNet gain: +${(committed.outputQuantity-recycled)*result.amount} ${title(output.name)}" else ""
        val announcement=when(plan) {
            BackpackCatalog.Plan.KINDLE_LUMEN -> "Kindled ${result.amount} net Lumen"
            BackpackCatalog.Plan.PRESS_STONE -> if(result.amount==1) "Crafted Stone" else "Crafted ${result.amount} Stone"
            BackpackCatalog.Plan.MOSSBOUND_PICK -> "Crafted Mossbound Pick"
        }
        return WorkshopReceipt("Last craft: $name","Spent $spent\nMade $made$net",announcement,true)
    }
    val reason=when((result as? CraftResult.Rejected)?.reason) {
        null -> "Too exhausted to craft."
        CraftDenial.MISSING_INGREDIENTS -> "Not enough carried materials for that quantity."
        CraftDenial.OUTPUT_STACK_FULL -> "Not enough room in the output stack for that quantity."
        CraftDenial.ALREADY_OWNED -> "You already have a Mossbound Pick."
        CraftDenial.INVALID_QUANTITY -> "That recipe does not allow this quantity."
        CraftDenial.UNAVAILABLE -> "That craft is no longer available."
    }
    return WorkshopReceipt("Not crafted: $name","$reason\nNothing was spent.","$reason Nothing was spent.",false)
}

/** One wrapping native node, not an action or repeated live announcement. */
internal fun workshopReceiptView(context:Context,receipt:WorkshopReceipt):TextView=TextView(context).apply {
    fun dp(value:Int)=(value*resources.displayMetrics.density+.5f).toInt()
    text="${receipt.title}\n${receipt.details}"
    textSize=15f
    FieldworkSkin.recipeBody(this)
    setPadding(dp(12),dp(10),dp(12),dp(10))
    background=GradientDrawable().apply {
        setColor(0xff241a33.toInt())
        cornerRadius=dp(9).toFloat()
        setStroke(dp(1).coerceAtLeast(1),if(receipt.crafted) FieldworkSkin.amber else FieldworkSkin.lilac)
    }
    importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_YES
    ViewCompat.setScreenReaderFocusable(this,true)
}
