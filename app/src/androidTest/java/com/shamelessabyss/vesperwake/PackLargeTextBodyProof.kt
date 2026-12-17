package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.FieldPack
import com.shamelessabyss.vesperwake.core.HotbarGlyph
import com.shamelessabyss.vesperwake.core.MaterialInspection
import com.shamelessabyss.vesperwake.core.PackSnapshot
import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.core.RecipeTracker

/** Detached Android body proof. Does not cover AlertDialog footer, window focus or TalkBack speech. */
internal fun Instrumentation.qualifyPackLargeTextBody() {
    runOnMainSync {
        val base=targetContext
        val override=Configuration(base.resources.configuration).apply {
            fontScale=1.7f
            orientation=Configuration.ORIENTATION_LANDSCAPE
            screenWidthDp=360
            screenHeightDp=240
        }
        val ctx=ContextThemeWrapper(base.createConfigurationContext(override),android.R.style.Theme_Material_Dialog_Alert)
        check(ctx.resources.configuration.fontScale>1.5f)
        fun dp(n:Int)=(ctx.resources.displayMetrics.density*n+.5f).toInt()
        fun descendants(root:View):List<View> = buildList {
            fun visit(v:View) {
                add(v)
                if(v is ViewGroup) for(i in 0 until v.childCount) visit(v.getChildAt(i))
            }
            visit(root)
        }
        fun effectiveLabels(root:View):List<String> = buildList {
            fun visit(v:View) {
                if(v.visibility!=View.VISIBLE ||
                    v.importantForAccessibility==View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS) return
                if(v.importantForAccessibility!=View.IMPORTANT_FOR_ACCESSIBILITY_NO) {
                    val label=v.contentDescription?.toString() ?: (v as? TextView)?.text?.toString()
                    if(!label.isNullOrBlank()) add(label)
                }
                if(v is ViewGroup) for(i in 0 until v.childCount) visit(v.getChildAt(i))
            }
            visit(root)
        }
        fun measure(container:ScrollView):List<View> {
            container.measure(View.MeasureSpec.makeMeasureSpec(dp(320),View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(dp(158),View.MeasureSpec.EXACTLY))
            container.layout(0,0,container.measuredWidth,container.measuredHeight)
            val views=descendants(container)
            for(v in views.filterIsInstance<TextView>()) {
                val layout=checkNotNull(v.layout) { "No layout: ${v.text}" }
                check(layout.lineCount>0 && layout.getLineEnd(layout.lineCount-1)>=v.text.length) { "Text truncated: ${v.text}" }
                check((0 until layout.lineCount).none { layout.getEllipsisCount(it)>0 }) { "Ellipsis: ${v.text}" }
                check(layout.height<=v.height-v.compoundPaddingTop-v.compoundPaddingBottom+1) { "Clipped native height: ${v.text}" }
            }
            return views
        }

        var browseRequests=0
        val empty=FieldPackContents(ctx,FieldPack.read(PackSnapshot(0,0,0,0,false))) { browseRequests++ }
        val emptyScroll=ScrollView(ctx).apply { addView(empty) }
        val emptyViews=measure(emptyScroll)
        val browse=emptyViews.filterIsInstance<Button>().single { it.text=="Inspect materials" }
        check(browse.height>=dp(48))
        check(effectiveLabels(emptyScroll).count { it=="Inspect materials" }==1)
        check(effectiveLabels(emptyScroll).none { it.contains("Equip",ignoreCase=true) })
        check(effectiveLabels(emptyScroll).count {
            it=="Browse all four materials, even with an empty pack. Your inventory stays unchanged."
        }==1)
        check(browse.performClick() && browseRequests==1)
        check(emptyViews.filterIsInstance<TextView>().count{it.text==FieldPack.EMPTY}==1)
        val starter="Field pick · Starter tool\nUsed automatically in Mine mode. No crafting needed."
        check(emptyViews.filterIsInstance<TextView>().count { it.text==starter }==1)
        check(effectiveLabels(emptyScroll).count { it==starter }==1)
        check(effectiveLabels(emptyScroll).none { "Mossbound pick" in it || "replaced" in it })

        val ownedScroll=ScrollView(ctx).apply {
            addView(FieldPackContents(ctx,FieldPack.read(PackSnapshot(0,0,0,0,true))))
        }
        val ownedViews=measure(ownedScroll)
        check(ownedViews.filterIsInstance<TextView>().count { it.text=="Mossbound pick  ·  Owned" }==1)
        check(effectiveLabels(ownedScroll).count {
            it=="Mossbound pick, owned. Used automatically in Mine mode."
        }==1)
        check(effectiveLabels(ownedScroll).none { it==starter })
        check(effectiveLabels(ownedScroll).count { it=="Field pick replaced by Mossbound. No separate tool selection." }==1)


        // A detached populated snapshot exercises stock row semantics; no living inventory is changed.
        val populated=FieldPackContents(ctx,FieldPack.read(PackSnapshot(4,1,5,1,false,HotbarGlyph.LUMEN))) {}
        val populatedScroll=ScrollView(ctx).apply { addView(populated) }
        val populatedViews=measure(populatedScroll)
        val labels=effectiveLabels(populatedScroll)
        for(name in listOf("Earth","Moss","Stone","Lumen")) {
            val first=labels.single { it.startsWith("$name, ") }
            check(labels.none { it.startsWith("$name  ·") }) { "Duplicate stock text candidate for $name" }
            val row=populatedViews.single { it.contentDescription?.toString()==first }
            check(ViewCompat.isScreenReaderFocusable(row) && !row.isClickable)
        }
        check(labels.single { it.startsWith("Lumen, ") }.contains("Selected for building"))

        // Tracked Kindle explains its real catalyst only when that ingredient is missing.
        val kindle=BackpackCatalog.Plan.KINDLE_LUMEN
        val press=BackpackCatalog.Plan.PRESS_STONE
        for((plan,lumen,needsStarter) in listOf(Triple(kindle,0,true),Triple(kindle,1,false),Triple(press,0,false))) {
            val quote=RecipeTracker.read(BackpackCatalog.fromStock(0,1,1,lumen,false),plan)
            if(needsStarter) check(quote.missingIngredients.single().tile==Tile.LUMEN)
            val pack=FieldPack.read(PackSnapshot(0,1,1,lumen,false))
            val body=ScrollView(ctx).apply { addView(FieldPackContents(ctx,pack,tracked=quote)) }
            measure(body)
            val entries=effectiveLabels(body)
            check(entries.count { "Find natural Lumen to start Kindle." in it }==if(needsStarter) 1 else 0)
            if(plan==kindle && lumen==1) check(entries.count { "Ingredients currently on hand." in it }==1)
        }

        // Choose an unavailable tracked recipe below the first card in a short popup.
        val stock=BackpackCatalog.fromStock(2,0,0,0,false)
        val tracking=RecipeTracker.read(stock,kindle)
        var opened:BackpackCatalog.Plan?=null
        var craftCalls=0
        val trackedBody=ScrollView(ctx).apply {
            addView(FieldPackContents(ctx,FieldPack.read(PackSnapshot(2,0,0,0,false)),
                tracked=tracking,onOpenTrackedRecipe={ opened=it }))
        }
        val shortcut=measure(trackedBody).filterIsInstance<Button>().single { it.text=="Open tracked recipe" }
        check(shortcut.height>=dp(48) && shortcut.performClick() && opened==kindle)
        val workshop=workshopContent(ctx,stock){ _,_->craftCalls++ }
        val workshopViews=measure(workshop)
        val filter=workshopViews.filterIsInstance<CheckBox>().single()
        val kindleCard=workshopViews.filterIsInstance<ViewGroup>().single { it.tag==kindle }
        val content=workshop.getChildAt(0)
        val heading=kindleCard.getChildAt(0)
        requestWorkshopRecipeReveal(workshop,checkNotNull(opened)) { false }
        check(workshop.scrollY==0 && revealWorkshopRecipe(workshop,checkNotNull(opened)))
        check(workshop.scrollY>0 &&
            content.top+kindleCard.top+heading.top-workshop.scrollY in 0 until workshop.height)
        check(!filter.isChecked && !workshopViews.filterIsInstance<Button>().single { it.text=="Craft Kindle Lumen" }.isEnabled)
        filter.isChecked=true
        check(!revealWorkshopRecipe(workshop,kindle))
        check(craftCalls==0)

        val suggestionName="Set quantity for Switchback"
        for((earth,stone,amount) in listOf(Triple(8,0,3),Triple(8,1,2))) {
            var submitted:Pair<BackpackCatalog.Plan,Int>?=null
            val suggestedWorkshop=workshopContent(ctx,BackpackCatalog.fromStock(earth,1,stone,1,false),
                suggestSwitchbackQuantity=true) { plan,qty -> check(submitted==null); submitted=plan to qty }
            val views=measure(suggestedWorkshop)
            val suggestion=views.filterIsInstance<Button>().single { it.text==suggestionName }
            val pressCard=views.filterIsInstance<ViewGroup>().single { it.tag==press }
            check(suggestion.parent===pressCard && suggestion.height>=dp(48) && suggestion.isEnabled)
            val craft=descendants(pressCard).filterIsInstance<Button>().single { it.text=="Craft Press Stone" }
            val single="Quantity 1 of ${earth/2}\nUses: 2 Earth\nProduces: 1 Stone"
            check(descendants(pressCard).filterIsInstance<TextView>().count { it.text==single }==1)
            val speech=ViewCompat.getStateDescription(suggestion)?.toString()
            check(speech=="Uses: ${2*amount} Earth. Produces: $amount Stone. Sets quantity only.")
            check(suggestion.performClick() && submitted==null && craft.text=="Craft Press Stone ×$amount")
            val picked="Quantity $amount of ${earth/2}\nUses: ${2*amount} Earth\nProduces: $amount Stone"
            check(measure(suggestedWorkshop).filterIsInstance<TextView>().count { it.text==picked }==1)
            check(suggestion.performClick() && submitted==null) // repeat never crafts either
            check(craft.performClick() && submitted==(press to amount))
        }
        for((earth,stone,fromShortcut) in listOf(
            Triple(8,0,false), // normal Workshop launch
            Triple(4,0,true),  // only two batches available, needs all three
            Triple(2,1,true),  // only one batch available, needs two
            Triple(8,2,true),  // one missing; normal quantity already one
            Triple(8,3,true),  // already packed
        )) {
            val noSuggestion=workshopContent(ctx,BackpackCatalog.fromStock(earth,1,stone,1,false),
                suggestSwitchbackQuantity=fromShortcut) { _,_-> error("Packing quote invoked craft") }
            check(measure(noSuggestion).filterIsInstance<Button>().none { it.text==suggestionName })
        }

        val zero=BackpackCatalog.fromStock(0,0,0,0,false)
        check(zero.materials.map { it.tile }==listOf(Tile.EARTH,Tile.MOSS,Tile.STONE,Tile.LUMEN))
        val camp=com.shamelessabyss.vesperwake.core.FieldConstruction.TRAIL_CAMP
        var siteSelections=0
        for(held in listOf(0,1)) {
            val quote=camp.quote(BackpackCatalog.fromStock(0,held,held,0,false))
            val pack=FieldPack.read(PackSnapshot(0,held,held,0,false))
            val contents=FieldPackContents(ctx,pack,construction=quote,onChooseCamp={siteSelections++})
            val body=ScrollView(ctx).apply { addView(contents) }
            val action=measure(body).filterIsInstance<Button>().single{it.text=="Choose camp site"}
            check(action.height>=dp(48) && action.isEnabled==(held==1))
            check(effectiveLabels(body).count { it.contains("Moss $held/1") && it.contains("Stone $held/1") }==1)
            action.performClick()
            check(siteSelections==held)
        }
        var campRecipeOpens=0
        for((earth,stone) in listOf(0 to 0, 2 to 0, 2 to 1)) {
            val catalog=BackpackCatalog.fromStock(earth,0,stone,0,false)
            val quote=camp.quote(catalog)
            val pack=FieldPack.read(PackSnapshot(earth,0,stone,0,false))
            val contents=FieldPackContents(ctx,pack,construction=quote,
                onChooseCamp={error("Site remains unavailable without Moss")},
                campGuidance=com.shamelessabyss.vesperwake.core.campMaterialGuidance(catalog),
                onPressCampStone={campRecipeOpens++})
            val body=ScrollView(ctx).apply { addView(contents) }
            val buttons=measure(body).filterIsInstance<Button>()
            val site=buttons.single { it.text=="Choose camp site" }
            check(!site.isEnabled)
            val press=buttons.singleOrNull { it.text=="Open Press Stone for camp" }
            check((press!=null)==(stone==0))
            if(press!=null) {
                check(press.height>=dp(48) && press.isEnabled && press.performClick())
                val labels=effectiveLabels(body)
                check(labels.any { it.contains("Mine surface Moss") })
                check(labels.any { it.contains(if(earth==0) "2 more Earth" else "enough Earth") })
            }
        }
        check(campRecipeOpens==2)
        // Only one route is shown: read the recipe with short stock, or select a site with materials.
        var stepSites=0
        var pressCards=0
        val stepCost=com.shamelessabyss.vesperwake.core.Sandbox.SWITCHBACK_STONE_COST
        for(stone in listOf(0,stepCost-1,stepCost+2)) {
            val earth=if(stone==stepCost-1) 2 else 0
            val quote=com.shamelessabyss.vesperwake.core.SwitchbackPacking.read(
                BackpackCatalog.fromStock(earth,0,stone,0,false))
            val pack=FieldPack.read(PackSnapshot(earth,0,stone,0,false))
            val body=ScrollView(ctx).apply {
                addView(FieldPackContents(ctx,pack,stepPacking=quote,onChooseStep={stepSites++},
                    onPressStone={pressCards++}))
            }
            val views=measure(body)
            val labels=effectiveLabels(body)
            check(labels.count { it.contains("$stone Stone carried · $stepCost required") }==1)
            check(labels.any { it=="Build a Switchback Step" })
            val action=views.filterIsInstance<Button>().single()
            check(action.height>=dp(48) && action.isEnabled && action.performClick())
            check(action.text==if(quote.materialsReady) "Choose step site" else "Open Press Stone recipe")
            if(quote.materialsReady) check(labels.any { it.contains("Check both treads for footing and headroom") })
            else if(quote.canPressMissingNow) check(labels.any { it.contains("Earth to press it") })
            else check(labels.any { it.contains("more Earth to press it") })
        }
        check(stepSites==1 && pressCards==2)
        // Detail is a per-material capacity readout, not a shared backpack or terrain-edit limit.
        val cap=com.shamelessabyss.vesperwake.core.Sandbox.MAX_EDITS
        val format=java.text.NumberFormat.getIntegerInstance(ctx.resources.configuration.locales[0])
        for(held in listOf(cap-1,cap)) {
            val snapshot=BackpackCatalog.fromStock(2,1,1,held,false)
            val card=checkNotNull(MaterialInspection.read(snapshot,Tile.LUMEN,Tile.AIR))
            val detail=materialInspectionContents(ctx,card)
            measure(detail)
            val capacity=effectiveLabels(detail).single { it.startsWith("Per-material limit:") }
            val state=if(held==cap) "Stack full. Use some before gathering more."
                else "Room for ${format.format(1)} more."
            check(capacity=="Per-material limit: ${format.format(cap)}. $state")
        }
        for(stack in zero.materials) {
            val card=checkNotNull(MaterialInspection.read(zero,stack.tile,Tile.AIR))
            val detail=materialInspectionContents(ctx,card)
            val views=measure(detail)
            val names=effectiveLabels(detail)
            val name=inspectionMaterialName(stack.tile)
            check(names.count { it==name }==1)
            check(names.count { it.startsWith("0 carried") }==1)
            check(names.any { it.contains("Inspecting does not select, reserve, or spend stock.") })
            check(views.none { it is Button || it.isClickable && it is TextView })
            val head=views.filterIsInstance<TextView>().single { it.text==name }
            check(ViewCompat.isAccessibilityHeading(head))
            if(stack.tile==Tile.LUMEN) {
                check(names.count { it=="Kindle Lumen" }==1)
                check(names.any { it.contains("Uses 1 Lumen") && it.contains("Produces 2 Lumen") && it.contains("Net +1 Lumen.") })
                val body=detail.getChildAt(0)
                check(body.height>detail.height) { "Short test viewport unexpectedly did not exercise scrolling" }
                detail.scrollTo(0,body.height)
                check(detail.scrollY>0 && detail.scrollY+detail.height>=body.bottom)
            }
        }
    }
}
