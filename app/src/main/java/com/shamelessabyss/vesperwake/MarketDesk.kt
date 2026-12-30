// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewConfiguration
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.shamelessabyss.vesperwake.VesperSurface.Kind

/** Paused trade desk. Choosing a shelf, item or quantity never spends anything.
 * Only the separate confirmation supplies a receipt to the session owner. */
internal class MarketDesk(context:Context,page:IntArray,quote:IntArray?,stage:Int,
                          private val request:(MarketOrder)->Unit,
                          private val close:()->Unit):LinearLayout(context) {
    private val art=MarketDeskArt(resources)
    private val parchment=0xffffdda5.toInt()
    private val pearl=0xfff6ecff.toInt()
    private val mint=0xff9ee9d7.toInt()
    private val rose=0xffffbfb6.toInt()
    private val lilac=0xffd7c7e8.toInt()
    private var book=MarketBook.read(page,quote,stage)
    private var shelf=book?.first
    private var choice:Int?=null
    private var waiting=false
    private var generation=0L
    private val items=column()
    private val scroll=ScrollView(context).apply {
        addView(items,-1,-2)
        isScrollbarFadingEnabled=false
    }

    init {
        orientation=VERTICAL
        background=VesperSurface(context,Kind.FRAME)
        setPadding(dp(12),dp(14),dp(12),dp(10))
        addView(scroll,LayoutParams(-1,-2,1f))
        show()
    }

    /** Called on the main thread after a successful order or a refused stale
     * review. Never retry, retain a pending quantity, or debit a local count. */
    fun refresh(page:IntArray,quote:IntArray?,stage:Int,message:String) {
        val latest=MarketBook.read(page,quote,stage)
        book=latest
        if(latest==null || shelf !in latest.shelves)shelf=latest?.first
        choice=null
        waiting=false
        show(message)
    }

    private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
    private fun column()=LinearLayout(context).apply { orientation=VERTICAL }
    private fun LinearLayout.row(view:View,gap:Int=4)=addView(view,LayoutParams(-1,-2).apply { topMargin=dp(gap) })
    private fun line(label:String,color:Int=lilac,size:Int=14,heading:Boolean=false)=TextView(context).apply {
        text=label
        setTextColor(color)
        textSize=size.toFloat()
        if(heading) {
            typeface=Typeface.create(Typeface.SERIF,Typeface.BOLD)
            if(Build.VERSION.SDK_INT>=28)isAccessibilityHeading=true
        }
    }

    private fun key(label:String,kind:Kind=Kind.KEY,active:Boolean=true,onPress:()->Unit):Button {
        val serial=generation
        return Button(context).apply {
            text=label
            isAllCaps=false
            setSingleLine(false)
            ellipsize=null
            textSize=15f
            letterSpacing=0f
            isSelected=kind==Kind.CURRENT
            background=VesperSurface(context,kind)
            setTextColor(when { !active -> lilac; kind==Kind.CURRENT -> mint; else -> parchment })
            minWidth=0
            minimumWidth=0
            minHeight=dp(48)
            minimumHeight=dp(48)
            setPadding(dp(10),dp(7),dp(10),dp(7))
            isEnabled=active
            setOnClickListener {
                if(active && isAttachedToWindow && serial==generation)onPress()
            }
        }
    }

    // Reflow according to the measured dialog, not the device orientation.
    // Keeping the child views intact also preserves review state on a fold.
    private fun across(threshold:Int,views:List<View>):LinearLayout =
        object:LinearLayout(context) {
            private var split:Boolean?=null
            init { views.forEach { addView(it) } }
            override fun onMeasure(w:Int,h:Int) {
                val horizontal=MeasureSpec.getSize(w)>=dp(threshold)*resources.configuration.fontScale
                if(horizontal!=split) {
                    split=horizontal
                    orientation=if(horizontal)HORIZONTAL else VERTICAL
                    for(i in 0 until childCount)getChildAt(i).layoutParams=LayoutParams(
                        if(horizontal)0 else -1,-2,if(horizontal)1f else 0f
                    ).apply {
                        if(i>0) { if(horizontal)marginStart=dp(5) else topMargin=dp(4) }
                    }
                }
                super.onMeasure(w,h)
            }
        }

    private fun show(notice:String="") {
        generation++
        items.removeAllViews()
        val current=book
        val selected=choice
        val title=when {
            waiting -> "Checking order"
            selected!=null -> "Review"
            else -> "Market"
        }
        items.row(LinearLayout(context).apply {
            gravity=Gravity.CENTER_VERTICAL
            addView(line(title,parchment,21,true),LayoutParams(0,-2,1f))
            addView(key("Close",Kind.KEY) { generation++;close() },LayoutParams(-2,-2))
        },0)
        if(notice.isNotBlank())items.row(line(notice,mint,15).apply {
            accessibilityLiveRegion=ACCESSIBILITY_LIVE_REGION_POLITE
        })
        when {
            current==null -> items.row(line("Quote unavailable. Close and reopen Market to check again.",rose))
            waiting -> items.row(line("Checking the latest offer and your supplies…",mint))
            else -> {
                val offers=column()
                if(selected==null)browse(offers,current) else review(offers,current,selected)
                items.row(across(540,listOf(wallet(current,selected),offers)))
            }
        }
        scroll.scrollTo(0,0)
    }

    private fun wallet(m:MarketBook,selected:Int?)=column().apply {
        val who=selected?.let { m.trader(it) } ?: m.keeper
        background=VesperSurface(context,Kind.INK)
        setPadding(dp(11),dp(7),dp(11),dp(12))
        row(line(who.label+"\n"+who.trade,parchment,17,true).apply {
            setCompoundDrawablesRelative(art.portrait(who,dp(54)),null,null,null)
            compoundDrawablePadding=dp(10)
            gravity=Gravity.CENTER_VERTICAL
        },0)
        row(line(m.location))
        row(line(if(m.balance<100)"Purse" else "Purse  ·  "+m.balance+" copper",pearl,15,true),9)
        val units=listOf("gold","silver","bronze","copper")
        val coins=units.indices.filter { m.denomination(it)>0 || it==3 && m.balance==0L }.map { i ->
            line(m.denomination(i).toString()+" "+units[i],parchment).apply {
                setCompoundDrawablesRelative(art.coin(i,dp(20)),null,null,null)
                compoundDrawablePadding=dp(4)
                gravity=Gravity.CENTER_VERTICAL
                contentDescription=text.toString()+when(i) {
                    0 -> ". One gold is one million copper."
                    1 -> ". One silver is ten thousand copper."
                    2 -> ". One bronze is one hundred copper."
                    else -> ""
                }
            }
        }
        coins.chunked(2).forEach { row(across(208,it)) }
        if(selected==null)row(line(m.inventory),8)
    }

    private fun browse(body:LinearLayout,m:MarketBook) {
        val tab=shelf
        if(tab==null) {
            body.row(line("No services are available here."))
            return
        }
        if(m.shelves.size>1)body.row(across(if(m.shelves.size==3)240 else 144,m.shelves.map { group ->
            key(group.title,if(group==tab)Kind.CURRENT else Kind.KEY) { shelf=group;show() }
        }),0)
        for(v in m.entries(tab)) {
            val status=m.unavailable(v)
            val price=m.price(v)
            val priceLine=when {
                price>0 -> "Earn $price copper"
                price<0 -> "Pay "+(-price)+" copper"
                else -> ""
            }
            val label=listOf(m.title(v),priceLine,status.orEmpty()).filter { it.isNotEmpty() }.joinToString("\n")
            body.row(key(label,Kind.MENU) { choice=v;show() }.apply {
                setCompoundDrawablesRelative(art.icon(v,dp(34)),null,null,null)
                compoundDrawablePadding=dp(10)
                setTextColor(if(status==null)pearl else lilac)
                gravity=Gravity.CENTER_VERTICAL or Gravity.START
                contentDescription=label+". Review details"
            },6)
        }
    }

    private fun review(body:LinearLayout,m:MarketBook,v:Int) {
        body.row(line(m.title(v),pearl,17,true).apply {
            setCompoundDrawablesRelative(art.icon(v,dp(39)),null,null,null)
            compoundDrawablePadding=dp(8)
            gravity=Gravity.CENTER_VERTICAL
        })
        body.row(line(m.description(v)))
        body.row(line(m.stock(v),pearl))
        if((v==163 || v==166) && m.timber>=2) {
            body.row(line("Quantity",parchment,15,true),8)
            body.row(across(192,listOf(163,166).map { n ->
                val title=if(n==163)"One log" else "All "+m.timber
                key(title,if(v==n)Kind.CURRENT else Kind.KEY,m.offered(n)) { choice=n;show() }
            }))
            if(!m.offered(166))body.row(line("Full stack  ·  "+m.unavailable(166)))
        }
        val delta=m.price(v)
        if(delta!=0L) {
            body.row(line(if(delta>0)"Receive $delta copper" else "Pay "+(-delta)+" copper",parchment,17,true),10)
            if(m.balance+delta>=0L)body.row(line("Balance after trade  ·  "+(m.balance+delta)+" copper"))
        }
        val order=m.order(v)
        val reason=m.unavailable(v)
        val prompt=if(reason!=null)reason else if(delta<0)"Affordable" else "Ready"
        body.row(line(prompt,if(order==null)rose else mint,15),8)
        val cancel=key(if(order==null)"Back to items" else "Cancel") { choice=null;show() }
        if(order==null)body.row(cancel) else {
            val confirm=key(if(delta==0L)"Confirm" else "Confirm trade",Kind.ACTION) {
                if(!waiting) {
                    waiting=true
                    show()
                    request(order)
                }
            }
            // On a short display a new button can appear under the finger
            // that chose an item or quantity. Ignore the rest of that gesture
            // and its second tap, without delaying TalkBack or keyboard clicks.
            val armedAt=SystemClock.uptimeMillis()+ViewConfiguration.getDoubleTapTimeout()
            confirm.setOnTouchListener { _,event -> event.downTime<armedAt }
            confirm.filterTouchesWhenObscured=true
            confirm.contentDescription=confirm.text.toString()+". "+m.title(v)+when {
                delta>0 -> ". Receive $delta copper"
                delta<0 -> ". Pay "+(-delta)+" copper"
                else -> ". "+m.description(v)
            }
            body.row(across(245,listOf(cancel,confirm)))
        }
    }
}
