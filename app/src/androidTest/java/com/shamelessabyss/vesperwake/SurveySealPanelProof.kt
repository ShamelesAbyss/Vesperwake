package com.shamelessabyss.vesperwake

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import com.shamelessabyss.vesperwake.core.CartographersSeal
import com.shamelessabyss.vesperwake.core.LivingWorldDescriptor
import com.shamelessabyss.vesperwake.core.LivingWorldPlan
import com.shamelessabyss.vesperwake.core.RegionAnomalies
import com.shamelessabyss.vesperwake.core.SurveyTableExhibit

/** Detached native text/control test. It owns no expedition. */
internal fun verifySurveySealPanel(context:Context) {
    val panel=surveyTablePanel(context)
    fun all():List<View> = buildList {
        fun visit(view:View) {
            add(view)
            if(view is ViewGroup) for(i in 0 until view.childCount) visit(view.getChildAt(i))
        }
        visit(panel)
    }
    fun control(title:String)=all().filterIsInstance<Button>().single { it.text==title }
    val code=all().single { it.tag=="survey-seal-code" } as TextView
    val input=all().single { it.tag=="survey-seal-input" } as EditText
    val status=all().single { it.tag=="survey-seal-status" } as TextView
    val initial=code.text.toString()
    check(initial==SurveyTableExhibit.read().seal && code.visibility==View.GONE && input.visibility==View.GONE)
    check(control("Show current seal").performClick() && code.visibility==View.VISIBLE && code.isTextSelectable)
    check(control("Enter another seal").performClick() && input.visibility==View.VISIBLE)
    input.setText(initial+" ")
    check(control("Load preview from seal").performClick())
    check(status.text.toString().contains("unchanged") && code.text.toString()==initial)
    val plan=LivingWorldPlan(LivingWorldDescriptor(LivingWorldDescriptor.Size.MEDIUM,-117L),
        anomalyMode=RegionAnomalies.Mode.HUSHWELL)
    val next=CartographersSeal.encode(plan)
    input.setText(next)
    check(control("Load preview from seal").performClick() && code.text.toString()==next)
    check(status.text.toString()=="Preview loaded. No expedition was opened.")
    check(all().filterIsInstance<TextView>().any { it.text=="Seed: -117" })
    check(all().filterIsInstance<TextView>().any { it.text==SurveyTableExhibit.NOTICE })
    check(control("Hide current seal").performClick() && code.visibility==View.GONE)
    check(control("Close seal entry").performClick() && input.visibility==View.GONE && status.visibility==View.GONE)
}
