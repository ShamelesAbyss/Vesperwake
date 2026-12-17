package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.app.Instrumentation
import android.content.res.Configuration
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import com.shamelessabyss.vesperwake.core.BackpackCatalog

/** Attached Android window with deliberately cramped dimensions, not an offscreen View test. */
@Suppress("DEPRECATION")
internal fun Instrumentation.verifyWorkshopKeyboardBoundaryForSmoke(activity:Activity) {
    lateinit var dialog:AlertDialog
    lateinit var scroll:ScrollView
    lateinit var minus:Button
    lateinit var plus:Button
    lateinit var max:Button
    lateinit var craft:Button
    lateinit var quantity:TextView
    var craftCalls=0
    runOnMainSync {
        val context=activity.createConfigurationContext(Configuration(activity.resources.configuration).apply {
            fontScale=1.6f
        })
        check(context.resources.configuration.fontScale==1.6f)
        val stock=BackpackCatalog.fromStock(earth=4,moss=0,stone=0,lumen=0,ownsMossboundPick=false)
        check(stock.formula("press-stone")?.maxBatch==2)
        scroll=workshopContent(context,stock){ _,_->craftCalls++ }
        val children=ArrayList<View>()
        fun collect(v:View) {
            children+=v
            if(v is ViewGroup) for(i in 0 until v.childCount) collect(v.getChildAt(i))
        }
        collect(scroll)
        fun button(desc:String)=children.filterIsInstance<Button>()
            .single { it.contentDescription?.toString()==desc }
        minus=button("Decrease Press Stone quantity")
        plus=button("Increase Press Stone quantity")
        max=button("Set Press Stone quantity to maximum")
        craft=children.filterIsInstance<Button>().single { it.text.toString()=="Craft Press Stone" }
        quantity=children.filterIsInstance<TextView>().single { it.text.toString()=="Quantity 1 of 2\nUses: 2 Earth\nProduces: 1 Stone" }
        dialog=AlertDialog.Builder(activity).setTitle("Workshop").setView(scroll).create()
    }
    try {
        runOnMainSync {
            dialog.show()
            val d=activity.resources.displayMetrics.density
            dialog.window!!.setLayout((300*d).toInt(),(220*d).toInt())
        }
        val limit=SystemClock.uptimeMillis()+5_000L
        var ready=false
        while(!ready && SystemClock.uptimeMillis()<limit) {
            runOnMainSync { ready=scroll.hasWindowFocus() && scroll.isLaidOut && scroll.canScrollVertically(1) }
            if(!ready) SystemClock.sleep(25L)
        }
        check(ready) { "Cramped Workshop did not gain focus or constrain the recipe scroll area" }
        setInTouchMode(false)
        fun activate(from:Button,to:Button,expectedAmount:Int,seedFocus:Boolean) {
            runOnMainSync {
                check(from.hasWindowFocus() && !from.isInTouchMode && from.isEnabled)
                if(seedFocus) check(from.requestFocus())
                check(from.isFocused && !craft.isFocused)
            }
            // Only seed focus programmatically. Native input dispatch activates each button;
            // repeat-steps rely on handoff, with no explicit focus request in between.
            sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            waitForIdleSync()
            runOnMainSync {
                check(dialog.isShowing && craftCalls==0)
                check(!from.isEnabled && !from.isFocused && to.isEnabled && to.isFocused && !craft.isFocused)
                check(quantity.text.toString()=="Quantity $expectedAmount of 2\nUses: ${2*expectedAmount} Earth\nProduces: $expectedAmount Stone")
                check(craft.text.toString()==if(expectedAmount==1) "Craft Press Stone" else "Craft Press Stone ×2")
            }
        }
        activate(plus,minus,2,true)
        activate(minus,plus,1,false)
        activate(max,minus,2,true)
        activate(minus,plus,1,false)
    } finally {
        runOnMainSync { dialog.dismiss() }
    }
}
