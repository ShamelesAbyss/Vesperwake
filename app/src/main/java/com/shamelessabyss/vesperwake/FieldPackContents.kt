package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.shamelessabyss.vesperwake.core.FieldPack
import com.shamelessabyss.vesperwake.core.HotbarGlyph

/** Read-only contents for the modal owner. No click, quantity mutation, routing or capacity claims. */
internal class FieldPackContents(context:Context,pack:FieldPack):LinearLayout(context) {
    private val painter=HotbarGlyphPainter()
    private val ink=0xfff2e9f8.toInt()
    private val soft=0xffd5c3e5.toInt()
    private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()

    init {
        orientation=VERTICAL
        setPadding(dp(14),dp(4),dp(14),dp(12))
        section(FieldPack.MATERIALS)
        if(pack.materials.isEmpty()) addView(label(FieldPack.EMPTY,14f,soft))
        for(item in pack.materials) addView(row(item.glyph,item.count.toString(),item.note,item.spoken,item.selected))
        section(FieldPack.TOOLS)
        if(pack.hasMossboundPick) {
            addView(row(HotbarGlyph.PICK,"Owned","Used automatically in Mine mode.",
                "Mossbound pick, owned. Used automatically in Mine mode.",false))
        } else {
            addView(label("No crafted tools carried.",14f,soft))
        }
    }

    private fun label(string:String,size:Float,color:Int)=TextView(context).apply {
        text=string; textSize=size; setTextColor(color)
    }

    private fun section(text:String) {
        val heading=label(text,14f,0xfff4cf9d.toInt())
        heading.setPadding(0,dp(10),0,dp(6))
        if(Build.VERSION.SDK_INT>=28) heading.isAccessibilityHeading=true
        addView(heading)
    }

    private fun row(glyph:HotbarGlyph,quantity:String,note:String,spoken:String,selected:Boolean):View {
        val item=LinearLayout(context).apply {
            orientation=HORIZONTAL; gravity=Gravity.CENTER_VERTICAL
            minimumHeight=dp(52); setPadding(dp(7),dp(6),dp(8),dp(6))
            val bg=GradientDrawable().apply {
                setColor(0xff241a33.toInt())
                cornerRadius=dp(9).toFloat()
                setStroke(dp(1),if(selected) 0xfff4cf9d.toInt() else 0xff554563.toInt())
            }
            background=bg
            layoutParams=LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT).apply { bottomMargin=dp(6) }
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_YES
            if(Build.VERSION.SDK_INT>=28) isScreenReaderFocusable=true
            contentDescription=spoken
        }
        item.addView(object:View(context) {
            override fun onDraw(canvas:Canvas) {
                super.onDraw(canvas)
                painter.draw(canvas,0f,0f,minOf(width,height).toFloat(),glyph,selected,false)
            }
        }.apply {
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },LayoutParams(dp(34),dp(34)))
        val words=LinearLayout(context).apply {
            orientation=VERTICAL; setPadding(dp(8),0,0,0)
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(label("${glyph.label}  ·  $quantity",16f,ink))
            addView(label(if(selected) "Selected for building. $note" else note,13f,soft))
        }
        item.addView(words,LayoutParams(0,LayoutParams.WRAP_CONTENT,1f))
        return item
    }
}
