// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.Typeface
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Runtime owns verification, cancellation and any navigation. */
internal interface MenuSaveOwner {
    fun requestMenuSave(returnToMenu:Boolean, done:(Boolean)->Unit)
    fun canReturnToMenu():Boolean
}

internal class ExpeditionSheet(context:Context, private val live:()->Boolean,
                               private val owner:MenuSaveOwner?=context as? MenuSaveOwner):ScrollView(context) {
    private val body=LinearLayout(context).apply {
        orientation=LinearLayout.VERTICAL
        setPadding(dp(14),dp(4),dp(14),dp(12))
    }
    private val notice=TextView(context).apply {
        accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        setTextColor(FieldworkSkin.amber)
        textSize=16f
        visibility=View.GONE
    }
    private val saves=mutableListOf<Button>()
    private var ticket:Any?=null
    private fun dp(v:Int)=(v*resources.displayMetrics.density+.5f).toInt()
    init { addView(body) }

    private fun action(label:String,primary:Boolean=false,run:()->Unit)=Button(context).apply {
        text=label
        isAllCaps=false
        minWidth=0
        textSize=16f
        FieldworkSkin.craftButton(this,primary)
        setPadding(dp(10),dp(9),dp(10),dp(9))
        setOnClickListener { if(live()) run() }
    }
    private fun pair(a:Button,b:Button) {
        body.addView(object:LinearLayout(context) {
            init { addView(a); addView(b) }
            override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int) {
                val wide=MeasureSpec.getSize(widthMeasureSpec)>=dp(286)*resources.configuration.fontScale
                val next=if(wide) HORIZONTAL else VERTICAL
                if(orientation!=next || a.layoutParams.width==LayoutParams.WRAP_CONTENT) {
                    orientation=next
                    for(button in listOf(a,b)) {
                        button.layoutParams=if(wide) LayoutParams(0,-2,1f).apply {
                            if(button===a) marginEnd=dp(6)
                        } else LayoutParams(-1,-2)
                    }
                }
                super.onMeasure(widthMeasureSpec,heightMeasureSpec)
            }
        },LinearLayout.LayoutParams(-1,-2))
    }
    fun section(label:String) {
        body.addView(TextView(context).apply {
            text=label
            setTextColor(FieldworkSkin.lilac)
            typeface=Typeface.SERIF
            textSize=18f
            setPadding(dp(4),dp(8),0,dp(4))
            androidx.core.view.ViewCompat.setAccessibilityHeading(this,true)
        })
    }
    fun row(label:String,run:()->Unit) { body.addView(action(label,run=run)) }
    fun row(a:String,first:()->Unit,b:String,second:()->Unit) {
        pair(action(a,run=first),action(b,run=second))
    }
    fun primary(resume:()->Unit) {
        val back=action("Resume",true,resume)
        val save=action("Save") { save(false) }
        save.isEnabled=owner!=null
        if(owner==null) save.text="Save unavailable"
        saves.add(save)
        pair(back,save)
        if(owner?.canReturnToMenu()==true) {
            val exit=action("Save & Return to Main Menu") { save(true) }
            saves.add(exit)
            body.addView(exit)
        }
        body.addView(notice)
    }
    private fun save(exit:Boolean) {
        val runtime=owner ?: return
        if(ticket!=null || !live() || (exit && !runtime.canReturnToMenu())) return
        val current=Any()
        ticket=current
        saves.forEach { it.isEnabled=false }
        notice.visibility=View.VISIBLE
        notice.text="Saving…"
        runtime.requestMenuSave(exit) { success ->
            if(ticket===current && live()) {
                ticket=null
                notice.text=if(success) "Saved and verified." else "Save could not be verified. Stay here and try again."
                saves.forEachIndexed { i,button -> button.isEnabled=i==0 || runtime.canReturnToMenu() }
            }
        }
    }
}
