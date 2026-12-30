package com.shamelessabyss.vesperwake

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.FieldPack
import com.shamelessabyss.vesperwake.core.HotbarGlyph
import com.shamelessabyss.vesperwake.core.PackSnapshot

/** Must be called on the main thread from the existing native Field Pack smoke. */
internal fun verifyFieldworkAccessibilityForSmoke(context:Activity) = withAttachedAccessibilityFixture(context) { fixture ->
    fun walk(view:View):Sequence<View> = sequence {
        yield(view)
        if(view is ViewGroup) for(i in 0 until view.childCount) yieldAll(walk(view.getChildAt(i)))
    }
    fun node(view:View):AccessibilityNodeInfoCompat {
        check(view.isAttachedToWindow) { "Fieldwork accessibility probe view is detached" }
        return AccessibilityNodeInfoCompat.wrap(view.createAccessibilityNodeInfo())
    }
    // The real native pause menu needs no gameplay/save owner to expose its controls.
    var pauseLive=true
    val pauseClicks=mutableListOf<String>()
    val pause=ExpeditionSheet(context,{ pauseLive },null)
    pause.primary { pauseClicks.add("resume") }
    pause.row("Field diagnostics",PauseSeal.DIAGNOSTICS) { pauseClicks.add("diagnostics") }
    pause.row("Audio",PauseSeal.AUDIO,{ pauseClicks.add("audio") },
        "Controls",PauseSeal.CONTROLS,{ pauseClicks.add("controls") })
    fixture.mountAccessibilityFixture(pause)
    val pauseButtons=walk(pause).filterIsInstance<Button>().toList()
    check(pauseButtons.none { it.text.toString().startsWith("Save") })
    val resume=pauseButtons.single { it.text=="Resume expedition" }
    val diagnostics=pauseButtons.single { it.text=="Field diagnostics" }
    check(node(resume).isClickable && node(diagnostics).isClickable)
    check(node(resume).className==Button::class.java.name && node(diagnostics).className==Button::class.java.name)
    check(resume.performClick() && diagnostics.performClick() && pauseClicks==listOf("resume","diagnostics"))
    val audio=pauseButtons.single { it.text=="Audio" }
    val controlButton=pauseButtons.single { it.text=="Controls" }
    val pauseRow=audio.parent as ViewGroup
    val originalA=audio.layoutParams
    val originalB=controlButton.layoutParams
    val unit=context.resources.displayMetrics.density*context.resources.configuration.fontScale
    for(span in listOf(235,376,235,376)) {
        val px=(span*unit).toInt()
        pauseRow.measure(View.MeasureSpec.makeMeasureSpec(px,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
        pauseRow.layout(0,0,pauseRow.measuredWidth,pauseRow.measuredHeight)
        check(audio.layoutParams===originalA && controlButton.layoutParams===originalB)
        check(audio.width>0 && controlButton.width>0 && node(audio).isClickable && node(controlButton).isClickable)
        if(span==235)check(audio.width==px && controlButton.width==px && audio.bottom<=controlButton.top)
        else check(audio.right<controlButton.left || controlButton.right<audio.left)
    }
    check(audio.performClick() && controlButton.performClick() && pauseClicks.takeLast(2)==listOf("audio","controls"))
    pauseLive=false
    check(diagnostics.performClick() && audio.performClick() && controlButton.performClick())
    check(pauseClicks==listOf("resume","diagnostics","audio","controls"))

    // Put a non-recipe between recipe labels: the second recipe must not inherit a positional plan.
    val switchback="Switchback Step: 3 Stone · two treads"
    val choices=listOf(FieldworkChoice("Craft first",BackpackCatalog.Plan.PRESS_STONE),
        FieldworkChoice(switchback),FieldworkChoice("Craft last",BackpackCatalog.Plan.KINDLE_LUMEN))
    val recipeRows=FieldworkRows(context,choices,BackpackCatalog.fromStock(2,0,0,0,false))
    val bound=recipeRows.getView(0,null,fixture) as TextView
    fixture.mountAccessibilityFixture(bound)
    check(node(bound).text.toString()=="Craft first\nReady · Earth 2/2")
    check(bound.compoundDrawablesRelative[0]!=null && recipeRows.isEnabled(0))
    check(recipeRows.getView(1,bound,fixture)===bound)
    check(node(bound).text.toString()==switchback && bound.compoundDrawablesRelative[0]==null)
    check(recipeRows.getView(2,bound,fixture)===bound)
    val last=node(bound).text.toString()
    check(last.startsWith("Craft last\nMissing materials") &&
        last.contains("Moss 0/1") && last.contains("Stone 0/1") && last.contains("Lumen 0/1") &&
        bound.compoundDrawablesRelative[0]!=null && recipeRows.isEnabled(2))

    val pack=FieldPackContents(context,FieldPack.read(PackSnapshot(2,0,0,0,false,HotbarGlyph.EARTH)))
    fixture.mountAccessibilityFixture(pack)
    val heading=walk(pack).filterIsInstance<TextView>().first { it.text.toString()==FieldPack.MATERIALS }
    check(node(heading).isHeading) { "Survey stock is not exposed as a heading" }
    val row=walk(pack).first { it.contentDescription?.toString()?.startsWith("Earth, 2.")==true }
    val info=node(row)
    check(info.isScreenReaderFocusable && !info.isClickable &&
        info.contentDescription?.toString()?.contains("Selected for building.")==true) {
        "Read-only Earth row lost grouped quantity/selection semantics"
    }
    val sent=mutableListOf<Pair<BackpackCatalog.Plan,Int>>()
    val batch=workshopContent(context,BackpackCatalog.fromStock(6,0,0,0,false)) { plan,amount ->
        sent.add(plan to amount)
    }
    fixture.mountAccessibilityFixture(batch)
    val controls=walk(batch).filterIsInstance<Button>().toList()
    val minus=controls.single { it.contentDescription=="Decrease Press Stone quantity" }
    val plus=controls.single { it.contentDescription=="Increase Press Stone quantity" }
    val commit=controls.single { it.text=="Craft Press Stone" }
    val max=controls.single { it.contentDescription=="Set Press Stone quantity to maximum" }
    check(!minus.isEnabled && plus.isEnabled && max.isEnabled)
    check(walk(batch).filterIsInstance<TextView>().any { it.text.toString()=="Quantity 1 of 3\nUses: 2 Earth\nProduces: 1 Stone" &&
        it.accessibilityLiveRegion==View.ACCESSIBILITY_LIVE_REGION_POLITE })
    check(plus.performClick() && commit.text=="Craft Press Stone ×2")
    check(max.performClick() && sent.isEmpty())
    check(!plus.isEnabled && !max.isEnabled && commit.text=="Craft Press Stone ×3")
    max.performClick()
    check(sent.isEmpty())
    plus.performClick()
    check(commit.text=="Craft Press Stone ×3" &&
        node(commit).stateDescription?.toString()=="3 batches. Uses: 6 Earth. Produces: 3 Stone")
    check(commit.performClick())
    check(sent==listOf(BackpackCatalog.Plan.PRESS_STONE to 3))
    check(minus.performClick() && minus.performClick())
    minus.performClick()
    check(!minus.isEnabled && commit.text=="Craft Press Stone")
    check(node(commit).stateDescription?.toString()=="Ready to craft")
    check(controls.none { it.contentDescription?.toString()?.contains("Mossbound Pick quantity")==true })
    val kindle=workshopContent(context,BackpackCatalog.fromStock(0,2,2,1,false)) { _,_ ->
        error("Kindle availability inspection must not craft")
    }
    fixture.mountAccessibilityFixture(kindle)
    check(walk(kindle).filterIsInstance<TextView>().any {
        it.text.contains("Gross output: 2 Lumen") && it.text.contains("Net pack gain: +1 Lumen")
    })
    val kindleMax=walk(kindle).filterIsInstance<Button>().first { it.contentDescription=="Set Kindle Lumen quantity to maximum" }
    check(kindleMax.performClick())
    val kindleCommit=walk(kindle).filterIsInstance<Button>().first { it.text=="Craft Kindle Lumen ×2" }
    check(node(kindleCommit).stateDescription?.toString()=="2 batches. Uses: 2 Moss, 2 Stone, 1 starting Lumen (reused). Gross output: 4 Lumen · Net pack change: +2 Lumen")
    for(earth in listOf(0,2)) {
        val workshop=workshopContent(context,BackpackCatalog.fromStock(earth,0,0,0,false)) { _,_ ->
            error("Accessibility inspection must not craft")
        }
        fixture.mountAccessibilityFixture(workshop)
        val action=walk(workshop).filterIsInstance<Button>().first { it.text.toString()=="Craft Press Stone" }
        val actionNode=node(action)
        check(actionNode.isEnabled==(earth==2) &&
            actionNode.stateDescription?.toString()==if(earth==2)"Ready to craft" else "Missing 2 Earth") {
            "Press Stone did not expose spoken readiness"
        }
    }
}
