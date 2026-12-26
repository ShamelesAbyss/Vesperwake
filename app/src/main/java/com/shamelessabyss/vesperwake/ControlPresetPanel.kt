// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Only the draft changes here. No slot, including a saved one, is selected
 * for play by browsing the three tabs. */
internal class ControlPresetPanel(
    context:Context,private val book:ControlPresets,initial:ControlRole,wide:Boolean,feedback:String,
    private val draft:()->ControlSnapshot,private val select:(ControlRole)->Unit,
    private val restore:(ControlRole,ControlSnapshot)->Unit,jump:(String)->Unit
):LinearLayout(context) {
    private val density=resources.displayMetrics.density
    private fun dp(n:Int)=(n*density+.5f).toInt()
    private var role=initial
    private var replacing:ControlSnapshot?=null
    private val roles=mutableMapOf<ControlRole,Button>()
    private fun note(color:Int=FieldworkSkin.body)=TextView(context).apply {
        setTextColor(color)
        textSize=14f
        setPadding(dp(6),dp(4),dp(6),dp(4))
    }
    private val status=note(FieldworkSkin.seaGlass).apply {
        accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val details=note()
    private val save=action("Save")
    private val recall=action("Recall",true)
    private fun action(label:String,primary:Boolean=false)=Button(context).apply {
        text=label
        isAllCaps=false
        textSize=15f
        minWidth=dp(48)
        minimumWidth=dp(48)
        FieldworkSkin.craftButton(this,primary)
        setPadding(dp(6),dp(6),dp(6),dp(6))
    }

    // Measure actual text with the system font. Stack into full-width keys
    // rather than truncating or forcing a single row on a narrow Fold cover.
    private fun row(buttons:List<Button>)=object:LinearLayout(context) {
        init {
            gravity=Gravity.CENTER_VERTICAL
            for(button in buttons)addView(button,LayoutParams(0,-2,1f))
        }
        override fun onMeasure(w:Int,h:Int) {
            val needed=buttons.maxOf { b ->
                b.measure(MeasureSpec.UNSPECIFIED,MeasureSpec.UNSPECIFIED)
                b.measuredWidth
            }
            val stacked=needed*buttons.size>MeasureSpec.getSize(w)
            orientation=if(stacked)VERTICAL else HORIZONTAL
            buttons.forEach {
                val box=it.layoutParams as LayoutParams
                box.width=if(stacked)-1 else 0
                box.weight=if(stacked)0f else 1f
            }
            super.onMeasure(w,h)
        }
    }

    init {
        orientation=VERTICAL
        background=VesperSurface(context,VesperSurface.Kind.PAGE)
        setPadding(dp(6),dp(6),dp(6),dp(8))
        val pane=if(wide)"Wide" else "Cover"
        addView(note().apply {
            text="$pane presets"
            FieldworkSkin.heading(this)
        })
        for(r in ControlRole.entries) {
            val pixels=checkNotNull(nightButtonPixels(r.glyph))
            val badge=BitmapDrawable(resources,Bitmap.createBitmap(pixels,16,16,Bitmap.Config.ARGB_8888)).apply {
                setFilterBitmap(false)
                setBounds(0,0,dp(24),dp(24))
            }
            roles[r]=action(r.title).apply {
                setCompoundDrawablesRelative(null,badge,null,null)
                compoundDrawablePadding=dp(3)
                textSize=14f
                setOnClickListener {
                    select(r)
                    role=r
                    replacing=null
                    refresh()
                }
            }
        }
        addView(row(roles.values.toList()))
        addView(details)
        addView(row(listOf(recall,save)))
        addView(status)
        addView(note().apply {
            text="Recall loads a setup. Save keeps the current settings on Apply. Move buttons in Pause → Edit HUD layout."
        })
        addView(row(listOf("Grips","Layout").map { name ->
            action(name).apply { setOnClickListener { jump(name) } }
        }))
        addView(row(listOf("Actions","Display").map { name ->
            action(name).apply { setOnClickListener { jump(name) } }
        }))
        recall.setOnClickListener {
            if(replacing!=null) {
                replacing=null
                refresh("Saved controls kept.")
            } else {
                val value=book.recall(role,draft())
                if(value==null)refresh("This preset could not be read. Your controls are unchanged.")
                else restore(role,value)
            }
        }
        save.setOnClickListener {
            val candidate=draft()
            if(book.exists(role) && replacing!=candidate) {
                replacing=candidate
                refresh("Replace the saved ${role.title} controls?")
            } else {
                val staged=book.stage(role,candidate,replacing!=null)
                replacing=null
                refresh(if(staged)"${role.title} ready to save on Apply." else "Review these values before saving.")
            }
        }
        refresh(feedback)
    }

    private fun refresh(message:String="") {
        for((slot,key) in roles) {
            key.isSelected=slot==role
            FieldworkSkin.craftButton(key,key.isSelected)
            key.setPadding(dp(5),dp(6),dp(5),dp(6))
        }
        val existing=book.saved(role)
        val source=when {
            book.queued(role) -> "Pending"
            existing!=null -> "Saved"
            book.exists(role) -> "Unavailable"
            else -> "Starter"
        }
        val summary=existing?.let {
            val grips=if(it.profile.fixed)"Fixed" else "Floating"
            "$grips · Aim ${it.profile.aimSensitivity}% · Zoom ${it.zoom}%"
        } ?: role.tip
        details.text="$source · $summary"
        save.text=if(replacing!=null)"Replace" else "Save"
        recall.text=if(replacing!=null)"Keep saved" else "Recall"
        save.contentDescription="${save.text} ${role.title} controls"
        recall.contentDescription="${recall.text} ${role.title} controls"
        val active=book.activated?.title ?: ControlRole.entries.find { it.slot==book.original }?.title
            ?: if(book.original==3)"Mining" else "Custom"
        status.text=message.ifEmpty {
            if(book.activated==null)"Active layout · $active" else "On Apply · $active"
        }
    }
}
