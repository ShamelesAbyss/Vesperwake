// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.content.Context

/** Read only the WLD1 duel fields. In the overworld word 5 is an animal pose. */
internal class HuntFeedback(context:Context) {
    private val prefs=context.getSharedPreferences("night_hud",0)
    private var strength=prefs.getInt("impactMotion",1).coerceIn(0,2)
    private val readout=HuntReadout()

    fun settings(activity:Activity):AlertDialog =
        AlertDialog.Builder(activity,R.style.VesperFieldworkDialog)
            .setTitle("Combat screen shake")
            .setSingleChoiceItems(arrayOf("Off","Light","Full"),strength){dialog,which->
                strength=which
                prefs.edit().putInt("impactMotion",which).apply()
                dialog.dismiss()
            }.setNegativeButton("Cancel",null).create()

    // Recoil uses simulation age. It never sleeps, changes input or delays a turn.
    fun recoil(road:WaterRoad?,reduced:Boolean):Double {
        if(reduced || strength==0 || road?.duel!=true)return 0.0
        val w=road.wild ?: return 0.0
        val flags=w[5]
        val outcome=flags ushr 24 and 7
        val remaining=when {
            outcome==1 || outcome==3 -> (flags ushr 27 and 15)-7
            flags and 32!=0 -> (flags ushr 6 and 31)-17
            else -> 0
        }
        if(remaining<=0)return 0.0
        return (if(remaining and 2==0)1 else -1)*remaining*strength*.005
    }

    fun draw(b:LumenQuadBatch,font:LumenUiAtlas?,road:WaterRoad,x:Float,y:Float,
             unit:Float,heroX:Double,heroY:Double) {
        if(!road.duel)return
        readout.draw(b,font,road.wild ?: return,x,y,unit,heroX,heroY)
    }
}
