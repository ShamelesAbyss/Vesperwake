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
import com.shamelessabyss.vesperwake.core.SwitchbackPacking
import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.core.WorkshopQuantityKey
import com.shamelessabyss.vesperwake.core.boundedWorkshopQuantityFocus

/** Immersive native recipe book: snapshots are hints; the world worker rechecks every transaction. */
internal fun workshopContent(context:Context,snapshot:BackpackCatalog.Snapshot,
                             receipt:WorkshopReceipt?=null,
                             suggestSwitchbackQuantity:Boolean=false,
                             minerals:MineralStock?=null,
                             onMineral:((Int)->Unit)?=null,
                             vaultTool:VaultTool?=null,
                             onCraft:(BackpackCatalog.Plan,Int)->Unit):ScrollView {
    fun tileName(t:Tile)=t.name.lowercase().replaceFirstChar{it.uppercase()}
    fun dp(n:Int)=(context.resources.displayMetrics.density*n+.5f).toInt()
    val layout=LinearLayout(context).apply {
        orientation=LinearLayout.VERTICAL
        setPadding(dp(18),dp(6),dp(18),dp(16))
    }
    receipt?.let { layout.addView(workshopReceiptView(context,it)) }
    val tools=if(minerals!=null && onMineral!=null) MineralTool.entries.filterNot(minerals::owned) else emptyList()
    val readyCount=snapshot.recipes.count { it.status==BackpackCatalog.Status.READY && it.maxBatch>0 } +
        tools.count { it.missing(requireNotNull(minerals)).isEmpty() }
    val total=snapshot.recipes.size+tools.size
    val unavailable=ArrayList<View>(total-readyCount)
    val switchbackQuantity=if(suggestSwitchbackQuantity) SwitchbackPacking.read(snapshot)
        .takeIf { it.stoneMissing>1 && it.canPressMissingNow && it.pressBatchesForMissing>1 }
        ?.pressBatchesForMissing else null
    var onFilter:((CheckBox)->Unit)?=null
    if(readyCount in 1 until total) {
        layout.addView(CheckBox(context).apply {
            text="Ready recipes only ($readyCount of $total)"
            textSize=15f
            minHeight=dp(48)
            setTextColor(FieldworkSkin.body)
            buttonTintList=ColorStateList.valueOf(FieldworkSkin.amber)
            setOnCheckedChangeListener { _,checked ->
                unavailable.forEach { it.visibility=if(checked) View.GONE else View.VISIBLE }
                onFilter?.invoke(this)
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
        val card=LinearLayout(context).apply {
            orientation=LinearLayout.VERTICAL
            tag=recipe.plan
        }
        layout.addView(card)
        val title=when(recipe.plan) {
            BackpackCatalog.Plan.PRESS_STONE->"Press Stone"
            BackpackCatalog.Plan.KINDLE_LUMEN->"Kindle Lumen"
            BackpackCatalog.Plan.MOSSBOUND_PICK->"Mossbound Pick"
        }
        card.addView(TextView(context).apply {
            text=title; textSize=18f
            product(recipe.plan)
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
                val quote=workshopBatchQuote(recipe,amount)
                quantity.text="Quantity $amount of $limit\n${quote.spend}\n${quote.output}"
                // Transfer hardware focus while the old button is still enabled; otherwise
                // native traversal can escape the quantity row in a short landscape dialog.
                when(boundedWorkshopQuantityFocus(source,amount,limit,keyboardFocused)) {
                    WorkshopQuantityKey.LESS -> { minus.isEnabled=true; minus.requestFocus() }
                    WorkshopQuantityKey.MORE -> { plus.isEnabled=true; plus.requestFocus() }
                    else -> Unit
                }
                minus.isEnabled=amount>1; plus.isEnabled=amount<limit; max.isEnabled=amount<limit
                craft.text=if(amount==1) "Craft $title" else "Craft $title ×$amount"
                ViewCompat.setStateDescription(craft,if(amount==1) status else
                    "$amount batches. ${quote.spend}. ${quote.output}")
            }
            minus.setOnClickListener { button ->
                if(amount>1) { amount--; refresh(WorkshopQuantityKey.LESS,button.isFocused && !button.isInTouchMode) }
            }
            plus.setOnClickListener { button ->
                if(amount<recipe.maxBatch) { amount++; refresh(WorkshopQuantityKey.MORE,button.isFocused && !button.isInTouchMode) }
            }
            card.addView(quantity)
            val suggested=switchbackQuantity?.takeIf {
                recipe.plan==BackpackCatalog.Plan.PRESS_STONE && it in 2..recipe.maxBatch
            }
            if(suggested!=null) card.addView(Button(context).apply {
                text="Set quantity for Switchback"
                isAllCaps=false
                textSize=15f
                minHeight=dp(48)
                FieldworkSkin.craftButton(this)
                val quote=workshopBatchQuote(recipe,suggested)
                ViewCompat.setStateDescription(this,"${quote.spend}. ${quote.output}. Sets quantity only.")
                setOnClickListener {
                    if(amount!=suggested) { amount=suggested; refresh() }
                }
            })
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
    // Put mineral recipes inside this same scroll and filter. Appending them below
    // a full-height ScrollView used to push both tools outside compact displays.
    if(minerals!=null && onMineral!=null) {
        val heading=TextView(context).apply {
            text="Minerals · ${minerals.tool}"
            textSize=18f
            setPadding(0,dp(12),0,0)
            FieldworkSkin.recipeHeading(this)
            ViewCompat.setAccessibilityHeading(this,true)
        }
        layout.addView(heading)
        layout.addView(TextView(context).apply {
            text="Flint ${minerals.flint} · Copper ${minerals.copper} · Iron ${minerals.iron} · Stone ${minerals.stone}\n"+
                if(minerals.tier==2)"Your pick cuts copper and iron." else
                    "Mine exposed flint with any tool. The Mossbound Pick speeds mining but does not unlock metal."
            textSize=15f
            FieldworkSkin.recipeBody(this)
        })
        val target=vaultTool?.target(minerals)
        var destination=heading
        var shortcut="Mineral tools · ${minerals.tool}"
        for(tool in tools) {
            val missing=tool.missing(minerals)
            val status=if(missing.isEmpty())"Ready to craft" else "Missing $missing"
            val card=LinearLayout(context).apply {
                orientation=LinearLayout.VERTICAL
                addView(TextView(context).apply {
                    text="${tool.unlock} · $status"
                    textSize=15f
                    setPadding(0,dp(10),0,0)
                    FieldworkSkin.recipeBody(this)
                    if(tool==target) {
                        val goal=vaultTool.goal.title
                        val step=if(tool==vaultTool.goal)tool.title else "${tool.title} to mine copper for $goal"
                        shortcut="Vault · $step\n$status"
                        text="$step\n$text"
                        ViewCompat.setAccessibilityHeading(this,true)
                        destination=this
                    }
                })
                addView(Button(context).apply {
                    text="Craft ${tool.title} (${tool.cost} ${tool.ingredient} + ${tool.stone} Stone)"
                    isAllCaps=false
                    isEnabled=missing.isEmpty()
                    FieldworkSkin.craftButton(this)
                    ViewCompat.setStateDescription(this,"${tool.unlock}. $status")
                    setOnClickListener { if(isEnabled && missing.isEmpty())onMineral(tool.recipe) }
                })
            }
            if(missing.isNotEmpty())unavailable.add(card)
            layout.addView(card)
        }
        // A reachable shortcut on compact displays. Moving focus never crafts or changes the filter.
        layout.addView(Button(context).apply {
            text=shortcut
            isAllCaps=false
            FieldworkSkin.craftButton(this)
            // If this recipe is hidden, let the player return to the
            // checkbox and choose whether to show unavailable recipes.
            var anchor:TextView=destination
            if(target!=null)onFilter={ filter ->
                val hidden=(destination.parent as View).visibility==View.GONE
                anchor=if(hidden)filter else destination
                text=if(hidden)"Vault · Uncheck Ready recipes only to see ${target.title}" else shortcut
            }
            setOnClickListener {
                val scroll=layout.parent as? ScrollView ?: return@setOnClickListener
                anchor.isFocusableInTouchMode=true
                anchor.requestFocus()
                val card=anchor.parent as View
                scroll.scrollTo(0,anchor.top+if(card===layout)0 else card.top)
            }
        },if(receipt==null)1 else 2)
    }
    return ScrollView(context).apply { addView(layout) }
}

/** Reposition an already laid-out, still-owned Workshop; never filters or crafts. */
internal fun revealWorkshopRecipe(scroll:ScrollView,plan:BackpackCatalog.Plan):Boolean {
    val layout=scroll.getChildAt(0) as? LinearLayout ?: return false
    if(scroll.height<=0) return false
    val target=(0 until layout.childCount).asSequence().map(layout::getChildAt)
        .filterIsInstance<LinearLayout>().firstOrNull { it.tag==plan && it.visibility==View.VISIBLE }
        ?:return false
    val heading=target.getChildAt(0) as? TextView ?:return false
    if(!scroll.isInTouchMode) {
        heading.isFocusable=true
        heading.requestFocus()
    }
    scroll.scrollTo(0,(layout.top+target.top).coerceAtLeast(0))
    return true
}

/** Wait for a real layout without retaining an action after its modal is replaced. */
internal fun requestWorkshopRecipeReveal(scroll:ScrollView,plan:BackpackCatalog.Plan,owns:()->Boolean) {
    if(!owns()) return
    if(scroll.isLaidOut && !scroll.isLayoutRequested && scroll.height>0) {
        revealWorkshopRecipe(scroll,plan)
        return
    }
    scroll.addOnLayoutChangeListener(object:View.OnLayoutChangeListener {
        override fun onLayoutChange(v:View,left:Int,top:Int,right:Int,bottom:Int,
                                    oldLeft:Int,oldTop:Int,oldRight:Int,oldBottom:Int) {
            val current=owns()
            if(!current || scroll.height>0) {
                scroll.removeOnLayoutChangeListener(this)
                if(current) revealWorkshopRecipe(scroll,plan)
            }
        }
    })
}
