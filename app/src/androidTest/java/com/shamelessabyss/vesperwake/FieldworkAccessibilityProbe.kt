package com.shamelessabyss.vesperwake

import android.content.Context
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
internal fun verifyFieldworkAccessibilityForSmoke(context:Context) {
    fun walk(view:View):Sequence<View> = sequence {
        yield(view)
        if(view is ViewGroup) for(i in 0 until view.childCount) yieldAll(walk(view.getChildAt(i)))
    }
    fun node(view:View)=AccessibilityNodeInfoCompat.wrap(view.createAccessibilityNodeInfo())
    val pack=FieldPackContents(context,FieldPack.read(PackSnapshot(2,0,0,0,false,HotbarGlyph.EARTH)))
    val heading=walk(pack).filterIsInstance<TextView>().first { it.text.toString()==FieldPack.MATERIALS }
    check(node(heading).isHeading) { "Survey stock is not exposed as a heading" }
    val row=walk(pack).first { it.contentDescription?.toString()?.startsWith("Earth, 2.")==true }
    val info=node(row)
    check(info.isScreenReaderFocusable && !info.isClickable &&
        info.contentDescription?.toString()?.contains("Selected for building.")==true) {
        "Read-only Earth row lost grouped quantity/selection semantics"
    }
    for(earth in listOf(0,2)) {
        val workshop=workshopContent(context,BackpackCatalog.fromStock(earth,0,0,0,false)) {
            error("Accessibility inspection must not craft")
        }
        val action=walk(workshop).filterIsInstance<Button>().first { it.text.toString()=="Craft Press Stone" }
        val actionNode=node(action)
        check(actionNode.isEnabled==(earth==2) &&
            actionNode.stateDescription?.toString()==if(earth==2)"Ready to craft" else "Missing 2 Earth") {
            "Press Stone did not expose spoken readiness"
        }
    }
}
