// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo

/** A single wake or fold control. It has no equipment-action listener. */
internal class HotbarLatch(context:Context,private val wake:Boolean):View(context) {
    private val brush=Paint(Paint.ANTI_ALIAS_FLAG)
    private var open=false

    init {
        visibility=GONE
        isFocusable=true
        importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_YES
        defaultFocusHighlightEnabled=false
        if(wake)contentDescription="Show inventory hotbar"
    }

    fun label(count:Int,expanded:Boolean) {
        val text=if(expanded)"Fold empty material slots" else "Show $count empty material slots"
        if(text!=contentDescription) {
            open=expanded
            contentDescription=text
            tooltipText=text
            invalidate()
        }
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onInitializeAccessibilityNodeInfo(info:AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className="android.widget.Button"
    }

    override fun onDraw(c:Canvas) {
        val u=minOf(width,height)/24f
        c.save()
        c.translate((width-24*u)/2,(height-24*u)/2)
        c.scale(u,u)
        brush.style=Paint.Style.FILL
        brush.color=if(isPressed)0xfb443055.toInt() else 0xe8221938.toInt()
        c.drawRoundRect(1f,if(wake)5f else 2f,23f,if(wake)19f else 22f,4f,4f,brush)
        brush.style=Paint.Style.STROKE
        brush.strokeWidth=if(hasFocus())1.5f else .8f
        brush.color=if(hasFocus())0xffa9e7ce.toInt() else 0xffe8b379.toInt()
        c.drawRoundRect(1f,if(wake)5f else 2f,23f,if(wake)19f else 22f,4f,4f,brush)
        if(wake) {
            for(i in 0..2) {
                val x=4f+i*5.8f
                brush.color=if(i==1)0xffffdc98.toInt() else 0xffb599c5.toInt()
                c.drawRoundRect(x,9f,x+4f,15f,.7f,.7f,brush)
            }
        } else {
            // Twin corner brackets point outwards to show empty slots.
            for(sign in listOf(-1f,1f)) {
                val x=12f+sign*if(open)2f else 6f
                val dx=sign*if(open)3f else -3f
                brush.strokeWidth=1.5f
                c.drawLine(x,12f,x+dx,9f,brush)
                c.drawLine(x,12f,x+dx,15f,brush)
            }
        }
        c.restore()
    }
}
