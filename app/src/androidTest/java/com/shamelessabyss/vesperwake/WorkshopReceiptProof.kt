package com.shamelessabyss.vesperwake

import android.content.Context
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.CraftDenial
import com.shamelessabyss.vesperwake.core.CraftResult

/** Measures the actual scrolling body; not a physical fold or TalkBack claim. */
internal fun verifyWorkshopReceiptBodyForSmoke(base:Context) {
    val plan=BackpackCatalog.Plan.KINDLE_LUMEN
    val stock=BackpackCatalog.fromStock(2,0,0,2,false)
    val success=workshopReceipt(plan,CraftResult.Crafted(plan,1),stock.formula(plan.key))
    val denied=workshopReceipt(plan,CraftResult.Rejected(CraftDenial.MISSING_INGREDIENTS),null)
    val good="Last craft: Kindle Lumen\nSpent 1 Moss, 1 Stone, 1 Lumen\nMade 2 Lumen\nNet gain: +1 Lumen"
    val bad="Not crafted: Kindle Lumen\nNot enough carried materials for that quantity.\nNothing was spent."
    for(width in listOf(320,690)) {
        val cfg=Configuration(base.resources.configuration).apply {
            fontScale=1.7f; screenWidthDp=width; screenHeightDp=240
        }
        val ctx=ContextThemeWrapper(base.createConfigurationContext(cfg),android.R.style.Theme_Material_Dialog_Alert)
        fun dp(v:Int)=(ctx.resources.displayMetrics.density*v+.5f).toInt()
        for((receipt,expected) in listOf(success to good,denied to bad,null to null)) {
            var requests=0
            val scroll=workshopContent(ctx,stock,receipt) { _,_-> requests++ }
            scroll.measure(View.MeasureSpec.makeMeasureSpec(dp(width),View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(dp(158),View.MeasureSpec.EXACTLY))
            scroll.layout(0,0,scroll.measuredWidth,scroll.measuredHeight)
            val card=(scroll.getChildAt(0) as ViewGroup).getChildAt(0)
            if(expected!=null) {
                check(card is TextView && card.text.toString()==expected && !card.isClickable)
                check(card.importantForAccessibility==View.IMPORTANT_FOR_ACCESSIBILITY_YES)
                val lines=checkNotNull(card.layout)
                check(lines.lineCount>0 && lines.getLineEnd(lines.lineCount-1)==expected.length)
                check((0 until lines.lineCount).none { lines.getEllipsisCount(it)>0 })
                check(lines.height<=card.height-card.compoundPaddingTop-card.compoundPaddingBottom+1)
            } else {
                check(card is TextView && !card.text.contains("Last craft"))
            }
            check(scroll.canScrollVertically(1) && requests==0)
        }
    }
}
