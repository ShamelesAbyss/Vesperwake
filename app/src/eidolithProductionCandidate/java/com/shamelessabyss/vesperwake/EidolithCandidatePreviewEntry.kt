// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.shamelessabyss.vesperwake.core.WorldSlot

/** Existing title screen only; deliberately not an Activity, external route, or persisted setting. */
internal class EidolithCandidatePreviewEntry(private val activity:Activity):EidolithOwnerPreviewEntry {
    private var offerDialog:AlertDialog?=null
    private var preview:LinearLayout?=null
    private var hiddenMenu:View?=null
    private var playfield:EidolithOwnerPreviewPlayfield?=null

    override fun addAffordance(panel:LinearLayout,root:FrameLayout,menu:View,canStart:()->Boolean) {
        if(!EidolithCandidateProvider.active(activity.packageName)) return
        panel.addView(Button(activity).apply {
            text="EIDOLITH playability check"
            isAllCaps=false
            minHeight=(48*resources.displayMetrics.density).toInt()
            setOnClickListener {
                if(canStart() && offerDialog==null && preview==null) ask(root,menu,canStart)
            }
        },LinearLayout.LayoutParams(-2,-2))
    }

    private fun ask(root:FrameLayout,menu:View,canStart:()->Boolean) {
        val slot=WorldSlot.TWO // renderer admission only; no backing file or saved world
        val offer=EidolithCandidateProvider.showOwnerConsent(activity,slot) ?: return
        val dialog=AlertDialog.Builder(activity).setTitle("Start a temporary EIDOLITH check?")
            .setMessage("Play a fresh test world in memory. Existing worlds are not opened. Nothing is saved or shared. Vulkan may fall back; leaving ends the check.")
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Start check",null)
            .create()
        offerDialog=dialog
        dialog.setOnDismissListener {
            if(offerDialog===dialog) offerDialog=null
            EidolithCandidateProvider.dismissOwnerConsent(offer)
        }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val valid=offerDialog===dialog && canStart() && dialog.isShowing &&
                dialog.window?.decorView?.hasWindowFocus()==true && !activity.isFinishing && !activity.isDestroyed
            val session=EidolithCandidateProvider.approveOwnerConsent(offer,positive=true,foreground=valid)
            dialog.dismiss()
            if(session!=null) launch(root,menu,slot,session)
        }
    }

    private fun launch(root:FrameLayout,menu:View,slot:WorldSlot,session:EidolithTransientOwnerField) {
        val field=EidolithCandidateProvider.createOwnerPreviewPlayfield(activity,slot,session) ?: run {
            session.revoke(); return
        }
        playfield=field
        val caption=TextView(activity).apply {
            setTextColor(0xfff4e8fa.toInt())
            text="Temporary world · Aim down with the right stick to mine Moss."
            accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val endButton=Button(activity).apply {
            text="End check and return to title"
            isAllCaps=false
            minHeight=(48*resources.displayMetrics.density).toInt()
            setOnClickListener { stop() }
        }
        val copyButton=Button(activity).apply {
            text="Copy trial receipt"
            isAllCaps=false
            isEnabled=false
            minHeight=(48*resources.displayMetrics.density).toInt()
            setOnClickListener { source ->
                if(playfield!==field || !session.isLive() || !source.isAttachedToWindow ||
                    !source.hasWindowFocus() || activity.isFinishing || activity.isDestroyed) return@setOnClickListener
                val mode=if(field.observedEdit()) EidolithTitleTrialReceipt.SameTargetDraw.WITNESSED
                    else EidolithTitleTrialReceipt.SameTargetDraw.NOT_OBSERVED
                val receipt=EidolithTitleTrialReceipt.encode(mode)
                check(EidolithTitleTrialReceipt.decodeExact(receipt)==mode)
                val clipboard=activity.getSystemService(ClipboardManager::class.java)
                val copied=clipboard!=null && runCatching {
                    clipboard.setPrimaryClip(ClipData.newPlainText("EIDOLITH partial trial receipt",receipt))
                }.isSuccess
                if(copied) (source as Button).text="Trial receipt copied"
                source.announceForAccessibility(if(copied) "Partial trial receipt copied. Nothing was sent."
                    else "Could not copy the trial receipt.")
            }
        }
        val container=LinearLayout(activity).apply {
            orientation=LinearLayout.VERTICAL
            setBackgroundColor(0xff181026.toInt())
            addView(LinearLayout(activity).apply {
                orientation=LinearLayout.HORIZONTAL
                addView(endButton,LinearLayout.LayoutParams(0,-2,1f))
                addView(copyButton,LinearLayout.LayoutParams(0,-2,1f))
            },LinearLayout.LayoutParams(-1,-2))
            addView(caption,LinearLayout.LayoutParams(-1,-2))
            addView(field.view,LinearLayout.LayoutParams(-1,0,1f))
        }
        hiddenMenu=menu
        menu.visibility=View.INVISIBLE
        preview=container
        root.addView(container,FrameLayout.LayoutParams(-1,-1))
        val starter=object:View.OnLayoutChangeListener {
            override fun onLayoutChange(v:View,l:Int,t:Int,r:Int,b:Int,oldL:Int,oldT:Int,oldR:Int,oldB:Int) {
                if(r<=l || b<=t) return
                v.removeOnLayoutChangeListener(this)
                v.post {
                    if(playfield!==field || !v.isAttachedToWindow) return@post
                    if(!field.begin()) { stop(); return@post }
                    copyButton.isEnabled=true
                    observe(field,caption)
                }
            }
        }
        field.view.addOnLayoutChangeListener(starter)
    }

    private fun observe(field:EidolithOwnerPreviewPlayfield,caption:TextView) {
        // Bounded status poll, on UI only. No per-frame observers/counters, logs or persistence.
        var remaining=120
        val poll=object:Runnable {
            override fun run() {
                if(playfield!==field) return
                if(field.observedEdit()) {
                    caption.text="Mined target chunk witnessed in a Vulkan draw. Partial check only."
                } else if(remaining-- > 0) {
                    caption.postDelayed(this,500)
                } else {
                    caption.text="No qualified target draw recorded. End and restart to try again."
                }
            }
        }
        caption.post(poll)
    }

    override fun stop():Boolean {
        val had=offerDialog!=null || preview!=null
        EidolithCandidateProvider.backgroundOwnerConsent()
        val dialog=offerDialog
        offerDialog=null
        dialog?.dismiss()
        val field=playfield
        playfield=null
        field?.close()
        val content=preview
        preview=null
        (content?.parent as? FrameLayout)?.removeView(content)
        hiddenMenu?.visibility=View.VISIBLE
        hiddenMenu=null
        return had
    }
}
