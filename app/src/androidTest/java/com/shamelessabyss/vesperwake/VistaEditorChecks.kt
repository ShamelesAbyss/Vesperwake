// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.app.Instrumentation
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView

/** Run from the instrumentation thread with a resumed owner. Only the
 * editor under test sees the temporary preferences, even on failure. */
internal object VistaEditorChecks {
    fun verify(i:Instrumentation,owner:Activity)=verify(owner){ perform ->
        var outcome:Result<Unit>?=null
        i.runOnMainSync { outcome=runCatching(perform) }
        checkNotNull(outcome).getOrThrow()
    }

    // Each step leaves the UI queue free to deliver the AlertDialog action.
    fun verify(owner:Activity,ui:(()->Unit)->Unit) {
        val name="vista_editor_test_"+System.nanoTime()
        val prefs=owner.getSharedPreferences(name,0)
        val isolated=object:ContextWrapper(owner){
            override fun getSharedPreferences(key:String,mode:Int):SharedPreferences {
                check(key=="aion_scenery")
                return prefs
            }
        }
        val density=owner.resources.displayMetrics.density
        lateinit var view:AionView
        var showing:AlertDialog?=null
        fun size(dp:Int)=view.resize((dp*density+.5f).toInt(),(800*density+.5f).toInt())
        fun open(){
            check(showing?.isShowing!=true)
            val dialog=view.settings(owner)
            showing=dialog
            dialog.show()
            FieldworkSkin.decorateShown(dialog)
        }
        fun nodes(v:View):Sequence<View> = sequence {
            yield(v)
            if(v is ViewGroup)for(j in 0 until v.childCount)yieldAll(nodes(v.getChildAt(j)))
        }
        fun label(value:String):TextView=nodes(checkNotNull(showing).window!!.decorView)
            .filterIsInstance<TextView>().firstOrNull{it.text.toString().removePrefix("✦  ")==value}
            ?:error("Missing graphics option $value")
        fun click(value:String){check((label(value) as Button).performClick())}
        fun finish(id:Int){check(checkNotNull(showing).getButton(id).performClick())}
        fun overdrive(){
            label("Compact profile")
            check(label("Overdrive").isSelected && !label("Intense").isSelected)
            label("Vista detail  ·  Overdrive · 8192")
            label("Rain contrast  ·  Muted")
            label("Woodland mist  ·  Off")
        }

        try {
            // Legacy one-profile install. Read without mutating prior preferences.
            prefs.edit().putInt("profile",1).putInt("weather",1).putInt("sky",1)
                .putInt("chips",1).putBoolean("lamps",true).apply()
            ui {
                view=AionView(isolated)
                size(320)
                open()
                check(label("Balanced").isSelected && label("Medium").isSelected)
                label("Vista detail  ·  Medium · 1600")
                click("Overdrive")
                click("Intense")
                click("Vista detail  ·  Intense · 4096")
                click("Rain contrast  ·  Original")
                click("Rain contrast  ·  Soft")
                click("Woodland mist  ·  Original")
                overdrive()
                size(700)
                finish(AlertDialog.BUTTON_POSITIVE)
            }
            ui {
                check(prefs.getInt("compact_vista",-1)==4 && !prefs.contains("wide_vista"))
                open()
                label("Unfolded profile")
                check(label("Balanced").isSelected && label("Medium").isSelected)
                click("Efficiency")
                click("Low")
                click("Rain contrast  ·  Original")
                finish(AlertDialog.BUTTON_POSITIVE)
            }
            ui {
                view=AionView(isolated)
                size(740)
                open()
                check(label("Efficiency").isSelected)
                label("Rain contrast  ·  Soft")
                label("Vista detail  ·  Low · 800")
                label("Wet lamp glow  ·  Off")
                size(320)
                finish(AlertDialog.BUTTON_NEUTRAL)
            }
            ui {
                open()
                overdrive()
                click("Low")
                finish(AlertDialog.BUTTON_NEGATIVE)
            }
            ui {
                view=AionView(isolated)
                size(320)
                open()
                overdrive()
                showing!!.dismiss()
                size(740)
                open()
                check(label("Performance").isSelected && label("High").isSelected)
                label("Vista detail  ·  High · 2048")
                label("Rain contrast  ·  Original")
                label("Woodland mist  ·  Original")
                // An already open two-column sheet can shrink to 288dp.
                // The selected name may wrap but must stay inside its row.
                val row=label("Performance").parent as ViewGroup
                if(row.childCount==2){
                    val width=(246*density+.5f).toInt()
                    row.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
                    row.layout(0,0,width,row.measuredHeight)
                    for(j in 0 until row.childCount)with(row.getChildAt(j)){
                        check(top>=0 && bottom<=row.height){"Fold clipped a graphics button"}
                    }
                }
                check(prefs.getInt("sky",-1)==1 && prefs.getInt("profile",-1)==1)
            }
        } finally {
            ui { showing?.dismiss() }
            owner.deleteSharedPreferences(name)
        }
    }
}
