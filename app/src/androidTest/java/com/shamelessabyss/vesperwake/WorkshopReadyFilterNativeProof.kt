package com.shamelessabyss.vesperwake

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.TextView
import com.shamelessabyss.vesperwake.core.BackpackCatalog

/** Native widget semantics oracle; invoke on the main thread. No saved world required. */
internal fun verifyWorkshopReadyFilterForSmoke(context:Context) {
    OreChecks.verify(context)
    val fixture=BackpackCatalog.fromStock(earth=4,moss=0,stone=0,lumen=0,ownsMossboundPick=false)
    var calls=0
    val scroll=workshopContent(context,fixture) { _,_->calls++ }
    val descendants=ArrayList<View>()
    fun collect(view:View) {
        descendants.add(view)
        if(view is ViewGroup) for(i in 0 until view.childCount) collect(view.getChildAt(i))
    }
    collect(scroll)
    val filter=descendants.filterIsInstance<CheckBox>().single()
    check(filter.text.toString()=="Ready recipes only (1 of 3)" && !filter.isChecked)
    fun text(s:String)=descendants.filterIsInstance<TextView>().single { it.text.toString()==s }
    val first=text("Press Stone")
    val unavailable=listOf(text("Kindle Lumen"),text("Mossbound Pick"))
    val craft=text("Craft Press Stone") as Button
    val max=text("Set max: Press Stone") as Button
    fun shown(v:View)=v.visibility==View.VISIBLE && (v.parent as View).visibility==View.VISIBLE
    check(shown(first) && unavailable.all(::shown) && craft.isEnabled)
    check(max.performClick())
    // CompoundButton toggles before delegating to the optional OnClickListener.
    // The return value only reports listener consumption, not the checked state.
    filter.performClick()
    check(filter.isChecked)
    check(shown(first) && unavailable.none(::shown))
    check(craft.text.toString()=="Craft Press Stone ×2" && calls==0)
    filter.performClick()
    check(!filter.isChecked)
    check(unavailable.all(::shown) && craft.text.toString()=="Craft Press Stone ×2" && calls==0)
}
