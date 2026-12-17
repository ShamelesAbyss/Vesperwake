package com.shamelessabyss.vesperwake

import android.content.Context
import android.content.res.Configuration
import android.view.View
import android.widget.CheckedTextView
import android.widget.ListView
import com.shamelessabyss.vesperwake.core.BackpackCatalog

/** Exercise the same adapter used by the actual Workshop and material recipe picker constructors. */
internal fun qualifyRecipeTrackingWrapping(context:Context) {
    val scaled=context.createConfigurationContext(Configuration(context.resources.configuration).apply {
        fontScale=2f
    })
    val width=(176*scaled.resources.displayMetrics.density).toInt()
    val heightFloor=(48*scaled.resources.displayMetrics.density+.5f).toInt()
    fun verify(recipe:BackpackCatalog.Plan?,related:List<BackpackCatalog.Plan>?,position:Int,label:String) {
        var changed=false
        val dialog=recipeTrackingDialog(scaled,recipe,owns={ false },apply={ changed=true },
            cancel={ changed=true },related=related)
        dialog.create() // AlertController attaches the ListAdapter during onCreate, not Builder.create().
        check(!dialog.isShowing)
        val list=checkNotNull(dialog.listView)
        val adapter=checkNotNull(list.adapter)
        check(list.checkedItemPosition==position && list.isItemChecked(position))
        check(adapter.getItem(position).toString()==label)
        val row=adapter.getView(position,null,list) as CheckedTextView
        row.isChecked=list.isItemChecked(position) // Detached measurement of the actual selected item.
        row.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
        row.layout(0,0,row.measuredWidth,row.measuredHeight)
        val lines=checkNotNull(row.layout)
        check(row.text.toString()==label && row.measuredHeight>=heightFloor && lines.lineCount>1)
        check(lines.getLineEnd(lines.lineCount-1)==row.text.length)
        check((0 until lines.lineCount).all { lines.getEllipsisCount(it)==0 })
        val node=row.createAccessibilityNodeInfo()
        check(node.isCheckable && node.isChecked && node.text?.toString()==label && !changed)
    }
    verify(null,null,0,"No tracked recipe · Current")
    val pick=BackpackCatalog.Plan.MOSSBOUND_PICK
    verify(pick,listOf(pick),0,"Mossbound Pick · Current")
}

/** Detached native widget measurement; does not claim an actual fold or TalkBack session. */
internal fun qualifyPackEquipWrapping(context:Context) {
    val scaled=context.createConfigurationContext(Configuration(context.resources.configuration).apply {
        fontScale=2f
    })
    val density=scaled.resources.displayMetrics.density
    val list=ListView(scaled)
    val labels=arrayOf("Mine · Mossbound Pick · Current","Lumen · 8192 available · Current")
    val rows=fieldworkChoiceRows(scaled,labels)
    val width=(176*density).toInt()
    val heightFloor=(48*density+.5f).toInt()
    for(i in labels.indices) {
        val row=rows.getView(i,null,list) as CheckedTextView
        row.isChecked=true
        row.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
        row.layout(0,0,row.measuredWidth,row.measuredHeight)
        val lines=checkNotNull(row.layout)
        check(row.text.toString()==labels[i] && row.isChecked && row.measuredHeight>=heightFloor)
        check(lines.lineCount>1 && lines.getLineEnd(lines.lineCount-1)==row.text.length)
        check((0 until lines.lineCount).all { lines.getEllipsisCount(it)==0 })
        val node=row.createAccessibilityNodeInfo()
        check(node.isCheckable && node.isChecked && node.text?.toString()==labels[i])
    }
}
