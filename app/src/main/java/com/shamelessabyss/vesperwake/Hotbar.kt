package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import com.shamelessabyss.vesperwake.core.HotbarGlyph
import com.shamelessabyss.vesperwake.core.Tile

internal data class Stock(val earth:Int=0,val moss:Int=0,val stone:Int=0,val lumen:Int=0,val pick:Boolean=false)

internal class Hotbar(context:Context,private val openBackpack:()->Unit,private val choose:(Tile)->Unit):FrameLayout(context) {
    private val dp=resources.displayMetrics.density
    private val minimum=kotlin.math.ceil(48*dp).toInt()
    private val icons=if(BuildConfig.NIGHTFALL)NightPackIcons(resources) else null
    private val reader=context.getSystemService(AccessibilityManager::class.java)
    private var options=HotbarSettings.of()
    private val counts=IntArray(5)
    private var selection=4
    private var expanded=false
    private var touching=false
    private var dragging=false
    private var refreshPending=false
    private var revealSelection=false
    private var positions=emptyList<View>()
    private var cycleButton:android.widget.Button?=null
    private val wake=HotbarLatch(context,true)
    private val fold=HotbarLatch(context,false)
    private val row=LinearLayout(context).apply { gravity=Gravity.CENTER_VERTICAL }
    private val compact=HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled=false
        overScrollMode=View.OVER_SCROLL_NEVER
        addView(row,LayoutParams(-2,-2))
    }
    private val cells=HotbarGlyph.entries.map { glyph ->
        Cell(context,glyph,icons).apply {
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
        addView(compact,LayoutParams(-2,-2,Gravity.CENTER))
        addView(wake,LayoutParams(minimum,minimum,Gravity.CENTER))
        wake.setOnClickListener { showBelt() }
        fold.setOnClickListener {
            expanded=!expanded
            updateSlots()
        }
        refresh(Stock(),Tile.AIR)
    }
    private val prefs=context.getSharedPreferences("night_hud",0)
    private val sleep=Runnable {
        if(options.autoHide && !touching && !dragging && !hasFocus() &&
            reader?.isTouchExplorationEnabled!=true && isShown) {
            compact.visibility=GONE
            wake.visibility=VISIBLE
        }
    }

    fun configure(slots:Int=8,scale:Int=100,opacity:Int=100,hideEmpty:Boolean=false,autoHide:Boolean=false) {
        val next=HotbarSettings.of(slots,scale,opacity,hideEmpty,autoHide)
        if(next==options)return
        options=next
        compact.alpha=options.opacity/100f
        expanded=false
        revealSelection=true
        updateSlots()
        showBelt()
        requestLayout()
    }

    fun combat(action:Int,remaining:Int,span:Int) {
        if(positions.isNotEmpty() && cells[4].weapon(action,remaining,span))showBelt()
    }

    private fun showBelt() {
        removeCallbacks(sleep)
        if(wake.visibility==VISIBLE) {
            revealSelection=true
            wake.visibility=GONE
            compact.visibility=VISIBLE
        }
        if(options.autoHide && isAttachedToWindow)postDelayed(sleep,5000)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        showBelt()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(sleep)
        touching=false
        dragging=false
        super.onDetachedFromWindow()
    }

    override fun dispatchTouchEvent(event:MotionEvent):Boolean {
        if(event.actionMasked==MotionEvent.ACTION_DOWN)touching=true
        val handled=super.dispatchTouchEvent(event)
        // Blank space inside the movable frame stays transparent to aiming.
        if(!handled || event.actionMasked==MotionEvent.ACTION_CANCEL || event.actionMasked==MotionEvent.ACTION_UP) {
            touching=false
            if(refreshPending)updateSlots()
            if(handled && wake.visibility!=VISIBLE)showBelt()
        }
        return handled
    }

    private fun updateSlots() {
        if(positions.isEmpty())return
        refreshPending=touching || dragging
        if(refreshPending)return
        val mask=options.folded(counts,selection)
        if(mask==0)expanded=false
        for(i in 0..3) {
            val cell=cells[i]
            cell.visibility=if(!expanded && mask and (1 shl i)!=0 && !cell.hasFocus())GONE else VISIBLE
        }
        fold.visibility=if(mask==0)GONE else VISIBLE
        if(mask!=0)fold.label(Integer.bitCount(mask),expanded)
    }
    fun addCommands(cycle:View,craft:View,journal:View) {
        if(BuildConfig.NIGHTFALL) cycleButton=cycle as? android.widget.Button
        val all=cells+listOf(cycle,craft,journal)
        val order=prefs.getString("belt_order",null)?.split(",")?.mapNotNull { it.toIntOrNull() }
            ?.takeIf { it.sorted()==all.indices.toList() } ?: all.indices.toList()
        positions=order.map { all[it] }
        val edge=kotlin.math.ceil(48*dp).toInt()
        fun arrange() {
            row.removeAllViews()
            positions.forEach { row.addView(it,LinearLayout.LayoutParams(edge,edge)) }
            row.addView(fold,LinearLayout.LayoutParams(edge,edge))
            updateSlots()
        }
        fun swap(source:View,dest:View) {
            if(source===dest || source !in positions || dest !in positions) return
            positions=positions.map { when(it){source -> dest; dest -> source; else -> it} }
            prefs.edit().putString("belt_order",positions.joinToString(",") { all.indexOf(it).toString() }).apply()
            arrange()
            announceForAccessibility("Belt slot "+(positions.indexOf(source)+1))
        }
        arrange()
        for(item in all) {
            // Drag starts only after a deliberate long press on a material.
            // Releasing on itself inspects it, and dragging outside cancels.
            if(item in cells) item.setOnLongClickListener {
                dragging=it.startDragAndDrop(android.content.ClipData.newPlainText("Belt","Slot"),View.DragShadowBuilder(it),it,0)
                dragging
            }
            item.setOnDragListener { target,event ->
                val from=event.localState as? View
                if(from==null || from !in positions) false else when(event.action) {
                    android.view.DragEvent.ACTION_DROP -> {
                        if(from===target) openBackpack() else swap(from,target)
                        true
                    }
                    android.view.DragEvent.ACTION_DRAG_ENTERED -> { target.alpha=.68f; true }
                    android.view.DragEvent.ACTION_DRAG_EXITED -> { target.alpha=1f; true }
                    android.view.DragEvent.ACTION_DRAG_ENDED -> {
                        target.alpha=1f
                        if(dragging) {
                            dragging=false
                            updateSlots()
                            showBelt()
                        }
                        true
                    }
                    else -> true
                }
            }
            androidx.core.view.ViewCompat.addAccessibilityAction(item,"Move one slot left") { _,_ ->
                swap(item,positions[Math.floorMod(positions.indexOf(item)-1,positions.size)])
                true
            }
        }
    }
    override fun onMeasure(w:Int,h:Int) {
        if(positions.isNotEmpty()) {
            val side=options.side(MeasureSpec.getSize(h),minimum)
            var count=0
            for(i in 0 until row.childCount) {
                val item=row.getChildAt(i)
                if(item.visibility!=GONE)count++
                val lp=item.layoutParams
                if(lp.width!=side || lp.height!=side) {
                    lp.width=side
                    lp.height=side
                    item.forceLayout()
                    row.forceLayout()
                }
            }
            compact.layoutParams.width=options.span(MeasureSpec.getSize(w),side,count)
            compact.layoutParams.height=side
        }
        super.onMeasure(w,h)
    }
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
        super.onLayout(changed,l,t,r,b)
        if(revealSelection && compact.visibility==VISIBLE && !touching && !dragging) {
            revealSelection=false
            val target=cells[selection]
            val scroll=maxOf(0,target.right-compact.width).coerceAtMost(target.left)
            compact.scrollTo(compact.scrollX.coerceIn(scroll,target.left),0)
        }
    }
    fun refresh(stock:Stock,mode:Tile) {
        cycleButton?.let { setNightTool(it,mode) }
        counts[0]=stock.earth;counts[1]=stock.moss;counts[2]=stock.stone;counts[3]=stock.lumen
        counts[4]=if(stock.pick) 1 else 0
        val selected=when(mode) {
            Tile.EARTH->0; Tile.MOSS->1; Tile.STONE->2; Tile.LUMEN->3; else->4
        }
        for((i,c) in cells.withIndex()) {
            c.state(counts[i],mode!=Tile.AIR && i==selected || i==4 && mode==Tile.AIR)
        }
        if(selection!=selected && positions.isNotEmpty()) {
            expanded=false
            revealSelection=true
            showBelt()
            requestLayout()
        }
        selection=selected
        updateSlots()
    }
    private class Cell(context:Context, private val glyph:HotbarGlyph,private val icons:NightPackIcons?):View(context) {
        private val painter=HotbarGlyphPainter()
        private val text=Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface=Typeface.DEFAULT_BOLD }
        private var count=-1
        private var selected=false
        private var value=""
        private var icon:Drawable?=null
        private var tool:Drawable?=null
        private var active=0
        private var cooling=0
        init {
            isFocusable=true; isClickable=true; importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_YES
            defaultFocusHighlightEnabled=false // Our focus corners are distinct from the equipped border.
        }
        override fun drawableStateChanged() {
            super.drawableStateChanged()
            invalidate()
        }
        override fun onFocusChanged(gainFocus:Boolean,direction:Int,previouslyFocusedRect:Rect?) {
            super.onFocusChanged(gainFocus,direction,previouslyFocusedRect)
            invalidate()
        }
        fun state(quantity:Int,isActive:Boolean) {
            if(count==quantity && selected==isActive) return
            count=quantity; selected=isActive; isSelected=isActive
            value=count.coerceAtLeast(0).toString()
            if(icon==null || glyph==HotbarGlyph.PICK) {
                val badge=if(glyph!=HotbarGlyph.PICK)-glyph.ordinal-1 else if(count>0)MOSSBOUND_BADGE else 0
                icon=icons?.badge(badge,32)
            }
            describe()
            invalidate()
        }
        // The same weapon and recovery interval as the attack button. The
        // small pick remains the tap destination; this never arms a weapon.
        fun weapon(action:Int,remaining:Int,span:Int):Boolean {
            val next=HotbarSettings.weapon(action)
            val bars=HotbarSettings.recovery(action,remaining,span)
            val changed=active!=next
            if(!changed && bars==cooling)return false
            val label=changed || (cooling==0)!=(bars==0)
            if(changed) {
                active=next
                tool=if(active in 1..28)icons?.badge(active,32) else null
            }
            cooling=bars
            if(label)describe()
            invalidate()
            return changed
        }
        private fun describe() {
            val ownership=if(glyph==HotbarGlyph.PICK) (if(count>0) "Mossbound upgrade; select Mine" else "Surveyor pick; select Mine") else "$count available"
            val hand=if(active==0)"" else {
                val name=if(active==100)"Basic strike" else kitItemName(active)
                ", $name drawn"+if(cooling>0)", recovering" else ""
            }
            contentDescription="${glyph.label}, $ownership"+(if(selected) ", selected" else "")+hand
        }
        override fun onInitializeAccessibilityNodeInfo(info:AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.className="android.widget.Button"
            info.isSelected=selected
        }
        override fun onDraw(canvas:Canvas) {
            super.onDraw(canvas)
            val edge=(minOf(width,height)*.96f).coerceAtLeast(1f)
            painter.draw(canvas,(width-edge)/2,(height-edge)/2,edge,glyph,selected,
                count<=0 && glyph!=HotbarGlyph.PICK,focused=hasFocus(),badge=tool ?: icon,weapon=tool!=null,pressed=isPressed)
            if(glyph==HotbarGlyph.PICK) {
                if(tool!=null) {
                    val s=(edge*.30f).toInt()
                    val x=(edge*.15f).toInt()
                    val y=(edge*.53f).toInt()
                    text.style=Paint.Style.FILL
                    text.color=0xff271931.toInt()
                    canvas.drawCircle(x+s*.5f,y+s*.5f,s*.6f,text)
                    icon?.let { it.setBounds(x,y,x+s,y+s);it.draw(canvas) }
                }
                if(cooling>0) {
                    text.style=Paint.Style.FILL
                    text.color=0xff17142a.toInt()
                    canvas.drawRect(edge*.16f,edge*.76f,edge*.88f,edge*.89f,text)
                    text.color=0xff89ffdb.toInt()
                    canvas.drawRect(edge*.19f,edge*.79f,edge*(.19f+.66f*cooling/12),edge*.86f,text)
                }
                return
            }
            if(icons!=null && count==0 && !selected && !hasFocus())return
            text.textAlign=Paint.Align.RIGHT
            text.textSize=edge*.26f
            if(text.measureText(value)>edge*.75f)text.textSize*=edge*.75f/text.measureText(value)
            text.color=0xff110b1f.toInt(); text.style=Paint.Style.STROKE; text.strokeWidth=edge*.075f
            canvas.drawText(value,width-edge*.14f,height-edge*.17f,text)
            text.color=0xfff5edfb.toInt(); text.style=Paint.Style.FILL
            canvas.drawText(value,width-edge*.14f,height-edge*.17f,text)
        }
    }
}
