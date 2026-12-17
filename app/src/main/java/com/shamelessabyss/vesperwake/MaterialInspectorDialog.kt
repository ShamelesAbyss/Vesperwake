package com.shamelessabyss.vesperwake

import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.graphics.Rect
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.shamelessabyss.vesperwake.core.MaterialInspection
import com.shamelessabyss.vesperwake.core.Tile

/** One native dialog owns both inspector pages; the footer stays visible while content scrolls. */
internal fun materialInspectorDialog(
    context:Context,
    cards:List<MaterialInspection.Card>?,
    owns:(DialogInterface)->Boolean,
    returnToPack:()->Unit,
    startOn:Tile?=null,
    chooseTracking:((MaterialInspection.Card)->Unit)?=null
):AlertDialog {
    val builder=AlertDialog.Builder(context,R.style.VesperFieldworkDialog)
    val viewContext=builder.context
    fun dp(n:Int)=(viewContext.resources.displayMetrics.density*n+.5f).toInt()
    val host=FrameLayout(viewContext)
    var pageToken=0
    var controls=emptyList<Button>()
    val dialog=builder.setTitle("Material index").setView(host)
        .setNegativeButton("Close",null)
        .setPositiveButton("Field Pack") { origin,_ -> if(owns(origin)) returnToPack() }
        .create()

    fun focusAndReveal(target:Button):Boolean {
        if(!target.isAttachedToWindow || !target.isShown || !target.isEnabled ||
            !target.hasWindowFocus() || target.isInTouchMode || !target.requestFocus()) return false
        // A compact viewport may be shorter than the row. Request the whole
        // row; ScrollView reveals the portion it can fit without moving focus.
        target.requestRectangleOnScreen(Rect(0,0,target.width,target.height),true)
        return true
    }

    fun wireArrowFocus(from:Button,previous:Button?,next:Button?) {
        from.setOnKeyListener { _,key,event ->
            // Keep native activation, Tab, modifier shortcuts and touch unchanged.
            if(event.action!=KeyEvent.ACTION_DOWN || !event.hasNoModifiers() ||
                !from.isFocused || !owns(dialog)) false
            else when(key) {
                KeyEvent.KEYCODE_DPAD_UP -> previous?.let(::focusAndReveal) ?: false
                KeyEvent.KEYCODE_DPAD_DOWN -> next?.let(::focusAndReveal) ?: false
                else -> false
            }
        }
    }

    fun wireFocus() {
        val done=dialog.getButton(AlertDialog.BUTTON_POSITIVE) ?: return
        val close=dialog.getButton(AlertDialog.BUTTON_NEGATIVE) ?: return
        // The full uppercase phrase stacks the platform footer at large type,
        // which can clip Close in short panes. Keep its full spoken action.
        done.isAllCaps=false; close.isAllCaps=false
        done.contentDescription="Return to Field Pack"
        done.minHeight=dp(48); close.minHeight=dp(48)
        if(done.id==View.NO_ID) done.id=View.generateViewId()
        if(close.id==View.NO_ID) close.id=View.generateViewId()
        controls.forEachIndexed { i,button ->
            if(button.id==View.NO_ID) button.id=View.generateViewId()
            button.nextFocusDownId=controls.getOrNull(i+1)?.id ?: done.id
            button.nextFocusForwardId=button.nextFocusDownId
            button.nextFocusUpId=controls.getOrNull(i-1)?.id ?: View.NO_ID
            // ScrollView arrowScroll can only scroll partway to a clipped
            // linked row. Move focus first so one arrow always takes one row.
            wireArrowFocus(button,controls.getOrNull(i-1),controls.getOrNull(i+1) ?: done)
        }
        // Arrow order is independent of the platform's horizontal/stacked footer choice.
        done.nextFocusUpId=controls.lastOrNull()?.id ?: View.NO_ID
        done.nextFocusDownId=close.id
        done.nextFocusForwardId=close.id
        close.nextFocusUpId=done.id
        wireArrowFocus(done,controls.lastOrNull(),close)
        wireArrowFocus(close,done,null)
    }
    fun show(title:String,body:ScrollView,buttons:List<Button>,focus:Int?,spokenPage:String?) {
        dialog.setTitle(title)
        host.removeAllViews()
        host.addView(body,FrameLayout.LayoutParams(-1,-2))
        controls=buttons
        wireFocus()
        if(spokenPage!=null) ViewCompat.setAccessibilityPaneTitle(body,spokenPage)
        if(focus!=null) {
            val token=pageToken
            body.post {
                if(token==pageToken && owns(dialog) && !body.isInTouchMode) buttons.getOrNull(focus)?.let(::focusAndReveal)
            }
        }
    }
    fun button(label:String)=Button(viewContext).apply {
        id=View.generateViewId()
        text=label; textSize=16f; isAllCaps=false
        FieldworkSkin.craftButton(this)
    }
    lateinit var showIndex:(Int?,Boolean)->Unit
    fun detail(card:MaterialInspection.Card,index:Int,keyboard:Boolean) {
        val token=++pageToken
        val back=button("Back to materials")
        val track=if(card.links.isNotEmpty() && chooseTracking!=null)
            button("Choose a recipe to track").apply {
                setOnClickListener { if(token==pageToken && owns(dialog)) chooseTracking(card) }
            } else null
        val body=materialInspectionContents(viewContext,card,back,track)
        back.setOnClickListener {
            if(token==pageToken && owns(dialog)) showIndex(index,back.isFocused && !back.isInTouchMode)
        }
        show("Material details",body,listOfNotNull(back,track),if(keyboard) 0 else null,
            inspectionMaterialName(card.tile)+" material information")
    }
    showIndex={ previous,keyboard ->
        val token=++pageToken
        val list=LinearLayout(viewContext).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(18),0,dp(18),dp(12))
        }
        val items=cards.orEmpty().mapIndexed { index,card ->
            val selected=if(card.selected) " · Selected" else ""
            button("${inspectionMaterialName(card.tile)} · ${card.count} carried$selected").apply {
                setOnClickListener {
                    if(token==pageToken && owns(dialog)) detail(card,index,isFocused && !isInTouchMode)
                }
            }.also { list.addView(it,LinearLayout.LayoutParams(-1,-2)) }
        }
        if(items.isEmpty()) list.addView(TextView(viewContext).apply {
            text="The field is not ready yet. Inspect again once the world is visible."
            FieldworkSkin.recipeBody(this)
        })
        val body=ScrollView(viewContext).apply { addView(list) }
        show("Material index",body,items,if(keyboard) previous else null,
            if(previous==null) null else "Material choices")
    }
    val available=cards.orEmpty()
    val first=available.indexOfFirst { it.tile==startOn }
    if(first<0) showIndex(null,false) else detail(available[first],first,false)
    dialog.setOnShowListener {
        if(owns(dialog)) {
            wireFocus()
            if(!host.isInTouchMode) {
                // A return from Related recipes restores the action that opened it.
                // Fresh index/detail navigation still starts at the first local control.
                val reopen=if(first>=0 && controls.size==2) controls.lastOrNull() else controls.firstOrNull()
                reopen?.requestFocus()
            }
        }
    }
    return dialog
}
