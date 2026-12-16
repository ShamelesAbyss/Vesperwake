package com.shamelessabyss.vesperwake

import android.content.Context
import android.content.res.ColorStateList
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.core.WorkshopQuantityKey
import com.shamelessabyss.vesperwake.core.boundedWorkshopQuantityFocus

/** Immersive native recipe book: snapshots are hints; the world worker rechecks every transaction. */
internal fun workshopContent(context:Context,snapshot:BackpackCatalog.Snapshot,
                             onCraft:(BackpackCatalog.Plan,Int)->Unit):ScrollView {
    fun tileName(t:Tile)=t.name.lowercase().replaceFirstChar{it.uppercase()}
    fun dp(n:Int)=(context.resources.displayMetrics.density*n+.5f).toInt()
    val layout=LinearLayout(context).apply {
        orientation=LinearLayout.VERTICAL
        setPadding(dp(18),dp(6),dp(18),dp(16))
    }
    val readyCount=snapshot.recipes.count { it.status==BackpackCatalog.Status.READY && it.maxBatch>0 }
    val total=snapshot.recipes.size
    val unavailable=ArrayList<View>(total-readyCount)
    if(readyCount in 1 until total) {
        layout.addView(CheckBox(context).apply {
            text="Ready recipes only ($readyCount of $total)"
            textSize=15f
            minHeight=dp(48)
            setTextColor(FieldworkSkin.body)
            buttonTintList=ColorStateList.valueOf(FieldworkSkin.amber)
            setOnCheckedChangeListener { _,checked ->
                unavailable.forEach { it.visibility=if(checked) View.GONE else View.VISIBLE }
            }
        })
    } else {
        layout.addView(TextView(context).apply {
            text=if(readyCount==0) "No recipes ready. Check the ingredients below."
                else "All $total recipes are ready."
            textSize=15f
            FieldworkSkin.recipeBody(this)
        })
    }
    for(recipe in snapshot.recipes) {
        val card=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL }
        layout.addView(card)
        val title=when(recipe.plan) {
            BackpackCatalog.Plan.PRESS_STONE->"Press Stone"
            BackpackCatalog.Plan.KINDLE_LUMEN->"Kindle Lumen"
            BackpackCatalog.Plan.MOSSBOUND_PICK->"Mossbound Pick"
        }
        card.addView(TextView(context).apply {
            text=title; textSize=18f
            FieldworkSkin.recipeHeading(this)
            setPadding(0,dp(10),0,0)
            ViewCompat.setAccessibilityHeading(this,true)
        })
        val requirements=recipe.ingredients.joinToString(" · "){ "${tileName(it.tile)} ${it.held}/${it.required}" }
        val yield=recipe.outputTile?.let { "${recipe.outputQuantity} ${tileName(it)}" } ?: "Mossbound Pick"
        val reused=recipe.outputTile?.let { target -> recipe.ingredients.firstOrNull { it.tile==target }?.required }?:0
        val outputName=recipe.outputTile?.let(::tileName).orEmpty()
        val status=when(recipe.status) {
            BackpackCatalog.Status.READY -> "Ready to craft"
            BackpackCatalog.Status.NEEDS_INGREDIENTS -> "Missing "+recipe.ingredients.filter{it.missing>0}
                .joinToString(", "){ "${it.missing} ${tileName(it.tile)}" }
            BackpackCatalog.Status.OUTPUT_STACK_FULL -> "The output stack is full"
            BackpackCatalog.Status.ALREADY_OWNED -> "Already owned"
        }
        card.addView(TextView(context).apply {
            val produced=if(reused==0) "Produces: $yield" else
                "Gross output: $yield\nUses $reused $outputName you already carry. Net pack gain: +"+(recipe.outputQuantity-reused)+" $outputName."
            text="$requirements\n$produced\n$status"
            textSize=15f
            FieldworkSkin.recipeBody(this)
        })
        var amount=1
        val available=recipe.status==BackpackCatalog.Status.READY && recipe.maxBatch>0
        if(!available) unavailable.add(card)
        val stack=recipe.outputTool==null
        val craft=Button(context).apply {
            text="Craft $title"
            isEnabled=available
            ViewCompat.setStateDescription(this,status)
            FieldworkSkin.craftButton(this)
            setOnClickListener {
                if(available && amount in 1..recipe.maxBatch && (stack || amount==1)) onCraft(recipe.plan,amount)
            }
        }
        if(stack && available && recipe.maxBatch>1) {
            val quantity=TextView(context).apply {
                textSize=15f
                FieldworkSkin.recipeBody(this)
                accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
            }
            fun step(symbol:String,label:String)=Button(context).apply {
                text=symbol; textSize=19f
                contentDescription=label
                FieldworkSkin.craftButton(this)
                minWidth=dp(48)
            }
            val minus=step("−","Decrease $title quantity")
            val plus=step("+","Increase $title quantity")
            val max=step("Set max: $title","Set $title quantity to maximum").apply { textSize=15f }
            fun refresh(source:WorkshopQuantityKey?=null, keyboardFocused:Boolean=false) {
                val limit=recipe.maxBatch
                val output=recipe.outputQuantity*amount
                val material=tileName(requireNotNull(recipe.outputTile))
                val net=(recipe.outputQuantity-reused)*amount
                quantity.text=if(reused==0) "Quantity $amount of $limit" else
                    "Quantity $amount of $limit\nGross output: $output $material\nNet pack gain: +$net $material"
                // Transfer hardware focus while the old button is still enabled; otherwise
                // native traversal can escape the quantity row in a short landscape dialog.
                when(boundedWorkshopQuantityFocus(source,amount,limit,keyboardFocused)) {
                    WorkshopQuantityKey.LESS -> { minus.isEnabled=true; minus.requestFocus() }
                    WorkshopQuantityKey.MORE -> { plus.isEnabled=true; plus.requestFocus() }
                    else -> Unit
                }
                minus.isEnabled=amount>1; plus.isEnabled=amount<limit; max.isEnabled=amount<limit
                craft.text=if(amount==1) "Craft $title" else "Craft $title ×$amount"
                val summary=if(reused==0) "$amount batches, produces $output $material"
                    else "$amount batches, gross output $output $material, net pack gain +$net $material"
                ViewCompat.setStateDescription(craft,if(amount==1) status else summary)
            }
            minus.setOnClickListener { button ->
                if(amount>1) { amount--; refresh(WorkshopQuantityKey.LESS,button.isFocused && !button.isInTouchMode) }
            }
            plus.setOnClickListener { button ->
                if(amount<recipe.maxBatch) { amount++; refresh(WorkshopQuantityKey.MORE,button.isFocused && !button.isInTouchMode) }
            }
            card.addView(quantity)
            card.addView(LinearLayout(context).apply {
                orientation=LinearLayout.HORIZONTAL
                addView(minus,LinearLayout.LayoutParams(0,-2,1f).apply { marginEnd=dp(4) })
                addView(plus,LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=dp(4) })
            })
            max.setOnClickListener { button ->
                if(amount<recipe.maxBatch) {
                    amount=recipe.maxBatch
                    refresh(WorkshopQuantityKey.MAXIMUM,button.isFocused && !button.isInTouchMode)
                }
            }
            card.addView(max)
            refresh()
        }
        card.addView(craft)
    }
    return ScrollView(context).apply { addView(layout) }
}
