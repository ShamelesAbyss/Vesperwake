package com.shamelessabyss.vesperwake

import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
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
        .setPositiveButton("Return to Field Pack") { origin,_ -> if(owns(origin)) returnToPack() }
        .create()

    fun wireFocus() {
        val done=dialog.getButton(AlertDialog.BUTTON_POSITIVE) ?: return
        val close=dialog.getButton(AlertDialog.BUTTON_NEGATIVE) ?: return
        done.minHeight=dp(48); close.minHeight=dp(48)
        if(done.id==View.NO_ID) done.id=View.generateViewId()
        if(close.id==View.NO_ID) close.id=View.generateViewId()
        controls.forEachIndexed { i,button ->
            if(button.id==View.NO_ID) button.id=View.generateViewId()
            button.nextFocusDownId=controls.getOrNull(i+1)?.id ?: done.id
            button.nextFocusForwardId=button.nextFocusDownId
            button.nextFocusUpId=controls.getOrNull(i-1)?.id ?: View.NO_ID
        }
        // Arrow order is independent of the platform's horizontal/stacked footer choice.
        done.nextFocusUpId=controls.lastOrNull()?.id ?: View.NO_ID
        done.nextFocusDownId=close.id
        done.nextFocusForwardId=close.id
        close.nextFocusUpId=done.id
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
                if(token==pageToken && owns(dialog) && !body.isInTouchMode) buttons.getOrNull(focus)?.requestFocus()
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
