package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import com.shamelessabyss.vesperwake.core.HotbarGlyph
import com.shamelessabyss.vesperwake.core.Tile

internal data class Stock(val earth:Int=0,val moss:Int=0,val stone:Int=0,val lumen:Int=0,val pick:Boolean=false)

internal class Hotbar(context:Context,private val openBackpack:()->Unit,private val choose:(Tile)->Unit):FrameLayout(context) {
    private val dp=resources.displayMetrics.density
    private val row=LinearLayout(context).apply { gravity=Gravity.CENTER_VERTICAL }
    private val compact=HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled=false
        overScrollMode=View.OVER_SCROLL_NEVER
        addView(row,LayoutParams(-2,-2))
    }
    private val cells=HotbarGlyph.entries.map { glyph ->
        Cell(context,glyph).apply {
            setOnClickListener {
                val material=when(glyph) {
                    HotbarGlyph.EARTH->Tile.EARTH; HotbarGlyph.MOSS->Tile.MOSS
                    HotbarGlyph.STONE->Tile.STONE; HotbarGlyph.LUMEN->Tile.LUMEN; HotbarGlyph.PICK->Tile.AIR
                }
                choose(material)
            }
            setOnLongClickListener { openBackpack(); true }
            androidx.core.view.ViewCompat.replaceAccessibilityAction(this,
                androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
                "Open Field Pack") { _,_-> openBackpack(); true }
            row.addView(this,LinearLayout.LayoutParams((48*dp).toInt(),(48*dp).toInt()))
        }
    }
    init {
        contentDescription="Vesperwake inventory hotbar"
        addView(compact,LayoutParams(-2,-2,Gravity.CENTER_HORIZONTAL))
        refresh(Stock(),Tile.AIR)
    }
    fun sizeCells(side:Int) {
        for(cell in cells) if(cell.layoutParams.width!=side)
            cell.layoutParams=LinearLayout.LayoutParams(side,side)
    }
    fun refresh(stock:Stock,mode:Tile) {
        val counts=intArrayOf(stock.earth,stock.moss,stock.stone,stock.lumen,if(stock.pick) 1 else 0)
        val selected=when(mode) {
            Tile.EARTH->0; Tile.MOSS->1; Tile.STONE->2; Tile.LUMEN->3; else->4
        }
        for((i,c) in cells.withIndex()) {
            c.visibility=View.VISIBLE
            c.state(counts[i],mode!=Tile.AIR && i==selected || i==4 && mode==Tile.AIR)
        }
    }
    private class Cell(context:Context, private val glyph:HotbarGlyph):View(context) {
        private val painter=HotbarGlyphPainter()
        private val text=Paint(Paint.ANTI_ALIAS_FLAG)
        private var count=-1
        private var selected=false
        init {
            isFocusable=true; isClickable=true; importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_YES
            defaultFocusHighlightEnabled=false // Our focus corners are distinct from the equipped border.
        }
        override fun onFocusChanged(gainFocus:Boolean,direction:Int,previouslyFocusedRect:Rect?) {
            super.onFocusChanged(gainFocus,direction,previouslyFocusedRect)
            invalidate()
        }
        fun state(quantity:Int,isActive:Boolean) {
            if(count==quantity && selected==isActive) return
            count=quantity; selected=isActive; isSelected=isActive
            val ownership=if(glyph==HotbarGlyph.PICK) (if(count>0) "Mossbound upgrade; select Mine" else "Surveyor pick; select Mine") else "$count available"
            contentDescription="${glyph.label}, $ownership"+(if(selected) ", selected" else "")
            invalidate()
        }
        override fun onInitializeAccessibilityNodeInfo(info:AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.className="android.widget.Button"
            info.isSelected=selected
        }
        override fun onDraw(canvas:Canvas) {
            super.onDraw(canvas)
            val edge=(minOf(width,height)*.96f).coerceAtLeast(1f)
            painter.draw(canvas,(width-edge)/2,(height-edge)/2,edge,glyph,selected,count<=0 && glyph!=HotbarGlyph.PICK,focused=hasFocus())
            if(glyph==HotbarGlyph.PICK) return
            val value=if(count>999) "999+" else count.coerceAtLeast(0).toString()
            text.textAlign=Paint.Align.RIGHT; text.textSize=edge*.22f
            text.color=0xff110b1f.toInt(); text.style=Paint.Style.STROKE; text.strokeWidth=edge*.075f
            canvas.drawText(value,width-edge*.08f,height-edge*.10f,text)
            text.color=0xfff5edfb.toInt(); text.style=Paint.Style.FILL
            canvas.drawText(value,width-edge*.08f,height-edge*.10f,text)
        }
    }
}
