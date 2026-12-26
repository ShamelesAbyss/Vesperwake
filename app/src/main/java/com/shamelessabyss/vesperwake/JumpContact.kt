// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.view.MotionEvent
import android.widget.Button

/** Direct touch fires on contact. performClick remains available to
 * keyboard and accessibility users and cannot repeat the touch jump. */
internal fun Button.jumpOnContact(available:()->Boolean, jump:()->Unit) {
    var announcing=false
    setOnClickListener { if(!announcing && available())jump() }
    setOnTouchListener { v,e ->
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                v.isPressed=v.isEnabled && available()
                if(v.isPressed)jump()
            }
            MotionEvent.ACTION_CANCEL -> v.isPressed=false
            MotionEvent.ACTION_UP -> {
                val notify=v.isPressed
                v.isPressed=false
                if(notify) {
                    announcing=true
                    try { v.performClick() } finally { announcing=false }
                }
            }
        }
        true
    }
}
