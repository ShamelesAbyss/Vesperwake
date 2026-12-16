package com.shamelessabyss.vesperwake

import android.content.Context
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.Tile

/** Immersive native recipe book: snapshots are hints; the world worker rechecks every transaction. */
internal fun workshopContent(context:Context,snapshot:BackpackCatalog.Snapshot,
                             onCraft:(BackpackCatalog.Plan)->Unit):ScrollView {
    fun tileName(t:Tile)=t.name.lowercase().replaceFirstChar{it.uppercase()}
    fun dp(n:Int)=(context.resources.displayMetrics.density*n+.5f).toInt()
    val layout=LinearLayout(context).apply {
        orientation=LinearLayout.VERTICAL
        setPadding(dp(18),dp(6),dp(18),dp(16))
    }
    for(recipe in snapshot.recipes) {
        val title=when(recipe.plan) {
            BackpackCatalog.Plan.PRESS_STONE->"Press Stone"
            BackpackCatalog.Plan.KINDLE_LUMEN->"Kindle Lumen"
            BackpackCatalog.Plan.MOSSBOUND_PICK->"Mossbound Pick"
        }
        layout.addView(TextView(context).apply {
            text=title; textSize=18f
            FieldworkSkin.recipeHeading(this)
            setPadding(0,dp(10),0,0)
            ViewCompat.setAccessibilityHeading(this,true)
        })
        val requirements=recipe.ingredients.joinToString(" · "){ "${tileName(it.tile)} ${it.held}/${it.required}" }
        val yield=recipe.outputTile?.let { "${recipe.outputQuantity} ${tileName(it)}" } ?: "Mossbound Pick"
        val status=when(recipe.status) {
            BackpackCatalog.Status.READY -> "Ready to craft"
            BackpackCatalog.Status.NEEDS_INGREDIENTS -> "Missing "+recipe.ingredients.filter{it.missing>0}
                .joinToString(", "){ "${it.missing} ${tileName(it.tile)}" }
            BackpackCatalog.Status.OUTPUT_STACK_FULL -> "The output stack is full"
            BackpackCatalog.Status.ALREADY_OWNED -> "Already owned"
        }
        layout.addView(TextView(context).apply {
            text="$requirements\nProduces: $yield\n$status"
            textSize=15f
            FieldworkSkin.recipeBody(this)
        })
        layout.addView(Button(context).apply {
            text="Craft $title"
            isEnabled=recipe.status==BackpackCatalog.Status.READY
            ViewCompat.setStateDescription(this,status)
            FieldworkSkin.craftButton(this)
            setOnClickListener { onCraft(recipe.plan) }
        })
    }
    return ScrollView(context).apply { addView(layout) }
}
