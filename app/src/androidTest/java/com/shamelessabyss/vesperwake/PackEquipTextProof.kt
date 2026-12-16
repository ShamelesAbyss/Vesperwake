package com.shamelessabyss.vesperwake

import android.content.Context
import android.content.res.Configuration
import android.view.View
import android.widget.CheckedTextView
import android.widget.ListView

/** Detached native widget measurement; does not claim an actual fold or TalkBack session. */
internal fun qualifyPackEquipWrapping(context:Context) {
    val scaled=context.createConfigurationContext(Configuration(context.resources.configuration).apply {
        fontScale=2f
    })
    val density=scaled.resources.displayMetrics.density
    val list=ListView(scaled)
    val labels=arrayOf("Mine · Mossbound Pick · Current","Lumen · 8192 available · Current")
    val rows=packEquipRows(scaled,labels)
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
