// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView

internal data class DisplayChoice(val shape:FrameShape,val hud:Int,val zoom:Int) {
    companion object {
        val scales=listOf(100,115,130)
        val zooms=listOf(85,100,125,150)
        private fun prefs(context:Context)=context.getSharedPreferences("vesper-display",Context.MODE_PRIVATE)
        fun read(context:Context):DisplayChoice {
            val p=prefs(context)
            return DisplayChoice(FrameShape.entries.firstOrNull { it.name==p.getString("aspect",null) } ?: FrameShape.AUTO,
                p.getInt("hud",100).takeIf { it in scales } ?: 100,
                p.getInt("zoom",100).takeIf { it in zooms } ?: 100)
        }
    }
    fun store(context:Context) {
        prefs(context).edit().putString("aspect",shape.name).putInt("hud",hud).putInt("zoom",zoom).apply()
    }
}

internal class DisplayPanel(context:Context,initial:DisplayChoice):ScrollView(context) {
    private fun dp(n:Int)=(resources.displayMetrics.density*n+.5f).toInt()
    private val body=LinearLayout(context).apply {
        orientation=LinearLayout.VERTICAL
        setPadding(dp(18),dp(8),dp(18),dp(16))
    }
    var choice=initial
        private set

    init {
        addView(body)
        options("World viewport",FrameShape.entries.map { it.label },initial.shape.ordinal) {
            choice=choice.copy(shape=FrameShape.entries[it])
        }
        body.addView(TextView(context).apply {
            text="Borders preserve proportions. Ratios rotate with the window. Small panes use Auto to keep controls reachable."
            setTextColor(FieldworkSkin.body)
            textSize=15f
        })
        options("HUD scale · limited by available space",DisplayChoice.scales.map { "$it%" },
            DisplayChoice.scales.indexOf(initial.hud)) { choice=choice.copy(hud=DisplayChoice.scales[it]) }
        options("Gameplay zoom",DisplayChoice.zooms.map { "$it%" },DisplayChoice.zooms.indexOf(initial.zoom)) {
            choice=choice.copy(zoom=DisplayChoice.zooms[it])
        }
    }
    private fun options(title:String,values:List<String>,selected:Int,change:(Int)->Unit) {
        body.addView(TextView(context).apply {
            text=title; textSize=18f; setTextColor(FieldworkSkin.amber)
            setPadding(0,dp(10),0,dp(4))
            androidx.core.view.ViewCompat.setAccessibilityHeading(this,true)
        })
        val group=RadioGroup(context)
        values.forEachIndexed { index,label ->
            val item=RadioButton(context).apply {
                id=View.generateViewId()
                text=label; textSize=16f
                minHeight=dp(48)
                setTextColor(FieldworkSkin.title)
                setOnClickListener { change(index) }
            }
            group.addView(item,RadioGroup.LayoutParams(-1,-2))
            if(index==selected) group.check(item.id)
        }
        body.addView(group)
    }
}
