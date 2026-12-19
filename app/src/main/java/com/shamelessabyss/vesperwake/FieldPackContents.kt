package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.RecipeTracker
import com.shamelessabyss.vesperwake.core.SwitchbackPacking
import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.core.FieldConstruction
import com.shamelessabyss.vesperwake.core.FieldPack
import com.shamelessabyss.vesperwake.core.HotbarGlyph
import com.shamelessabyss.vesperwake.core.materialHint
import com.shamelessabyss.vesperwake.core.CampMaterialGuidance
import com.shamelessabyss.vesperwake.core.PackEquipment

/** Read-only stock rows. Buttons navigate or ask the modal owner to arm a field action. */
internal class FieldPackContents(context:Context,pack:FieldPack,tracked:RecipeTracker.View?=null,
                                 construction:FieldConstruction.Quote?=null,
                                 onChooseCamp:(()->Unit)?=null,
                                 onOpenTrackedRecipe:((BackpackCatalog.Plan)->Unit)?=null,
                                 stepPacking:SwitchbackPacking.Quote?=null,
                                 onChooseStep:(()->Unit)?=null,
                                 onPressStone:(()->Unit)?=null,
                                 campGuidance:CampMaterialGuidance?=null,
                                 onPressCampStone:(()->Unit)?=null,
                                 onInspect:(()->Unit)?=null):LinearLayout(context) {
    private val painter=HotbarGlyphPainter()
    private val ink=0xfff2e9f8.toInt()
    private val soft=0xffd5c3e5.toInt()
    private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()

    init {
        orientation=VERTICAL
        setPadding(dp(14),dp(4),dp(14),dp(12))
        if(tracked!=null) trackedRecipe(tracked,onOpenTrackedRecipe)
        section(FieldPack.MATERIALS)
        if(onInspect!=null) {
            addView(Button(context).apply {
                text="Inspect materials"
                isAllCaps=false
                FieldworkSkin.craftButton(this)
                setOnClickListener { onInspect() }
            })
            addView(label("Browse all four materials, even with an empty pack. Your inventory stays unchanged.",13f,soft))
        }
        if(pack.materials.isEmpty()) addView(label(FieldPack.EMPTY,14f,soft))
        for(item in pack.materials) addView(row(item.glyph,item.count.toString(),item.note,item.spoken,item.selected))
        section(FieldPack.TOOLS)
        val effective=pack.tools.single { it.role==PackEquipment.ToolRole.EFFECTIVE_IN_MINE }
        when(effective.id) {
            PackEquipment.ItemId.MOSSBOUND_PICK -> {
                addView(row(HotbarGlyph.PICK,"Owned","Used automatically in Mine mode.",
                    "Mossbound pick, owned. Used automatically in Mine mode.",false))
                if(pack.tools.any { it.role==PackEquipment.ToolRole.STARTER_REPLACED })
                    addView(label("Field pick replaced by Mossbound. No separate tool selection.",13f,soft))
            }
            PackEquipment.ItemId.FIELD_PICK ->
                addView(label("Field pick · Starter tool\nUsed automatically in Mine mode. No crafting needed.",14f,soft))
            else -> error("Material stacks cannot be used as mining tools")
        }
        if(construction!=null) {
            section("Build a Trail Camp")
            val needed="Moss ${construction.moss.held}/${construction.moss.required} · Stone ${construction.stone.held}/${construction.stone.required}"
            val state=campGuidance?.text ?: construction.materialHint()
            addView(label("$needed\n$state",14f,soft))
            if(campGuidance?.showPressStone==true && !construction.materialsReady &&
                construction.stone.missing>0 && onPressCampStone!=null) addView(Button(context).apply {
                text="Open Press Stone for camp"
                isAllCaps=false
                minHeight=dp(48)
                ViewCompat.setStateDescription(this,"Opens recipe only. No materials spent.")
                FieldworkSkin.craftButton(this)
                setOnClickListener { onPressCampStone() }
            })
            if(onChooseCamp!=null) addView(Button(context).apply {
                text="Choose camp site"
                isAllCaps=false
                isEnabled=construction.materialsReady
                ViewCompat.setStateDescription(this,if(isEnabled) "No materials spent until you build" else "Missing materials")
                FieldworkSkin.craftButton(this)
                setOnClickListener { if(isEnabled) onChooseCamp() }
            })
        }
        stepPacking?.let { switchbackPacking(it,onChooseStep,onPressStone) }
    }

    private fun switchbackPacking(quote:SwitchbackPacking.Quote,onChoose:(()->Unit)?,onPress:(()->Unit)?) {
        section("Build a Switchback Step")
        val summary=when {
            quote.materialsReady -> "Materials ready. Check both treads for footing and headroom."
            quote.canPressMissingNow -> "Need ${quote.stoneMissing} Stone. You have the ${quote.earthForMissing} Earth to press it."
            else -> "Need ${quote.stoneMissing} Stone. Mine Stone, or gather ${quote.additionalEarthNeeded} more Earth to press it."
        }
        addView(label("${quote.stoneCarried} Stone carried · ${quote.stoneRequired} required\n$summary",14f,soft))
        val action=if(quote.materialsReady) onChoose else onPress
        if(action!=null) addView(Button(context).apply {
            text=if(quote.materialsReady) "Choose step site" else "Open Press Stone recipe"
            isAllCaps=false
            minHeight=dp(48)
            ViewCompat.setStateDescription(this, "Does not spend materials")
            FieldworkSkin.craftButton(this)
            setOnClickListener { action() }
        })
    }

    private fun trackedRecipe(item:RecipeTracker.View,onOpen:((BackpackCatalog.Plan)->Unit)?) {
        section("Tracking: "+trackedRecipeLabel(item.plan))
        val missing=item.missingIngredients.joinToString(", ") {
            "${it.missing} ${it.tile.name.lowercase()}"
        }
        val summary=when(item.observedStatus) {
            BackpackCatalog.Status.READY->"Ingredients currently on hand."
            BackpackCatalog.Status.NEEDS_INGREDIENTS->"Still needed: $missing."
            BackpackCatalog.Status.ALREADY_OWNED->"Already owned."
            BackpackCatalog.Status.OUTPUT_STACK_FULL->"Output stack is full."
        }
        val inputs=item.ingredients.joinToString(" · ") {
            "${it.tile.name.lowercase().replaceFirstChar{ ch -> ch.uppercase() }} ${it.held}/${it.required}"
        }
        val needsStarter=item.plan==BackpackCatalog.Plan.KINDLE_LUMEN &&
            item.missingIngredients.any { it.tile==Tile.LUMEN }
        val hint=if(needsStarter) "Find natural Lumen to start Kindle." else ""
        addView(label(listOf(inputs,summary,hint).filter(String::isNotEmpty).joinToString("\n"),14f,soft))
        if(onOpen!=null) addView(Button(context).apply {
            text="Open tracked recipe"
            isAllCaps=false
            minHeight=dp(48)
            FieldworkSkin.craftButton(this)
            setOnClickListener { onOpen(item.plan) }
        })
    }

    private fun label(string:String,size:Float,color:Int)=TextView(context).apply {
        text=string; textSize=size; setTextColor(color)
    }

    private fun section(text:String) {
        val heading=label(text,14f,0xfff4cf9d.toInt())
        heading.setPadding(0,dp(10),0,dp(6))
        ViewCompat.setAccessibilityHeading(heading,true)
        addView(heading)
    }

    private fun row(glyph:HotbarGlyph,quantity:String,note:String,spoken:String,selected:Boolean):View {
        val item=LinearLayout(context).apply {
            orientation=HORIZONTAL; gravity=Gravity.CENTER_VERTICAL
            minimumHeight=dp(52); setPadding(dp(7),dp(6),dp(8),dp(6))
            val bg=GradientDrawable().apply {
                setColor(if(selected) 0xff39294b.toInt() else 0xff241a33.toInt())
                cornerRadius=dp(9).toFloat()
                setStroke(dp(1),if(selected) 0xfff4cf9d.toInt() else 0xff554563.toInt())
            }
            background=bg
            layoutParams=LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT).apply { bottomMargin=dp(6) }
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_YES
            ViewCompat.setScreenReaderFocusable(this,true)
            contentDescription=spoken
        }
        item.addView(object:View(context) {
            override fun onDraw(canvas:Canvas) {
                super.onDraw(canvas)
                painter.draw(canvas,0f,0f,minOf(width,height).toFloat(),glyph,selected,false)
            }
        }.apply {
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },LayoutParams(dp(42),dp(42)))
        val words=LinearLayout(context).apply {
            orientation=VERTICAL; setPadding(dp(8),0,0,0)
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(label("${glyph.label}  ·  $quantity",16f,if(selected) FieldworkSkin.amber else ink).apply {
                setTypeface(typeface,android.graphics.Typeface.BOLD)
            })
            addView(label(if(selected) "Selected for building. $note" else note,13f,soft))
        }
        item.addView(words,LayoutParams(0,LayoutParams.WRAP_CONTENT,1f))
        return item
    }
}
