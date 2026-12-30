// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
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

    // Paint in the measured gutter. An icon can never push a label onto
    // a second line or change the player's button or scroll position.
    private class SealButton(context:Context,seal:PauseSeal?):Button(context) {
        private val d=resources.displayMetrics.density
        private val ink=Paint().apply { isFilterBitmap=false }
        private val box=Rect()
        private val art=seal?.let { Bitmap.createBitmap(it.pixels(),20,20,Bitmap.Config.ARGB_8888) }

        override fun getAccessibilityClassName():CharSequence = Button::class.java.name

        override fun onDraw(canvas:Canvas) {
            super.onDraw(canvas)
            val bitmap=art ?: return
            val lines=layout ?: return
            if(lines.lineCount!=1 || scrollX!=0 || scrollY!=0)return
            val rtl=layoutDirection==LAYOUT_DIRECTION_RTL
            val space=if(rtl)width-compoundPaddingLeft-lines.getLineRight(0)
                else compoundPaddingLeft+lines.getLineLeft(0)
            val size=PauseBorder.sealSize(d,space,height)
            if(size==0)return
            val left=if(rtl)width-(12*d).toInt()-size else (12*d).toInt()
            val top=(height-size)/2
            box.set(left,top,left+size,top+size)
            ink.alpha=if(isEnabled)255 else 95
            canvas.drawBitmap(bitmap,null,box,ink)
        }
    }

    private fun action(label:String,primary:Boolean=false,seal:PauseSeal?=null,run:()->Unit)=SealButton(context,seal).apply {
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
            private val first=LayoutParams(-1,-2)
            private val second=LayoutParams(-1,-2)
            init {
                orientation=VERTICAL
                addView(a,first)
                addView(b,second)
            }
            override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int) {
                val wide=MeasureSpec.getSize(widthMeasureSpec)>=dp(286)*resources.configuration.fontScale
                val next=if(wide) HORIZONTAL else VERTICAL
                if(orientation!=next) {
                    // Folding keeps the same two views, focus nodes and layout parameters.
                    first.width=if(wide)0 else LayoutParams.MATCH_PARENT
                    second.width=first.width
                    first.weight=if(wide)1f else 0f
                    second.weight=first.weight
                    first.marginEnd=if(wide)dp(6) else 0
                    first.resolveLayoutDirection(layoutDirection)
                    orientation=next
                }
                super.onMeasure(widthMeasureSpec,heightMeasureSpec)
            }
        },LinearLayout.LayoutParams(-1,-2))
    }
    fun section(label:String,field:WaterRoad?=null) {
        val picture=field?.let {
            Bitmap.createBitmap(PauseBorder.pixels(it),PauseBorder.W,PauseBorder.H,Bitmap.Config.ARGB_8888)
        }
        body.addView(object:TextView(context) {
            private val ink=Paint().apply { isFilterBitmap=false }
            private val box=Rect()
            override fun onDraw(canvas:Canvas) {
                super.onDraw(canvas)
                val lines=layout ?: return
                if(lines.lineCount!=1 || layoutDirection==LAYOUT_DIRECTION_RTL)return
                val l=(compoundPaddingLeft+lines.getLineRight(0)).toInt()+dp(12)
                val r=width-dp(4)
                if(r-l<dp(24))return
                val cy=(height+paddingTop-paddingBottom)/2
                val w=if(picture==null)0 else PauseBorder.sceneWidth(resources.displayMetrics.density,r-l,height)
                val end=if(w==0)r else r-w-dp(6)
                ink.color=0xff775380.toInt()
                canvas.drawRect(l.toFloat(),cy.toFloat(),end.toFloat(),(cy+dp(1)).toFloat(),ink)
                ink.color=FieldworkSkin.amber
                canvas.drawRect(l.toFloat(),(cy-dp(1)).toFloat(),(l+dp(3)).toFloat(),(cy+dp(2)).toFloat(),ink)
                if(w>0 && picture!=null) {
                    val top=cy-w/10
                    box.set(r-w,top,r,top+w/5)
                    canvas.drawBitmap(picture,null,box,ink)
                }
            }
        }.apply {
            text=label
            setTextColor(FieldworkSkin.lilac)
            typeface=Typeface.SERIF
            textSize=18f
            setPadding(dp(4),dp(8),0,dp(4))
            androidx.core.view.ViewCompat.setAccessibilityHeading(this,true)
        })
    }
    fun row(label:String,seal:PauseSeal?=null,run:()->Unit) {
        body.addView(action(label,seal=seal,run=run))
    }
    fun row(a:String,left:PauseSeal,first:()->Unit,b:String,right:PauseSeal,second:()->Unit) {
        pair(action(a,seal=left,run=first),action(b,seal=right,run=second))
    }
    fun primary(resume:()->Unit) {
        val back=action("Resume expedition",true,PauseSeal.RESUME,resume)
        val save=action("Save",seal=PauseSeal.SAVE) { save(false) }
        if(owner==null) { body.addView(back); return }
        saves.add(save)
        pair(back,save)
        if(owner.canReturnToMenu()) {
            val exit=action("Save & Return to Main Menu",seal=PauseSeal.EXIT) { save(true) }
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
