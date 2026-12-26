// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import kotlin.math.*

/** Read only the WLD1 duel fields. In the overworld word 5 is an animal pose. */
internal class HuntFeedback(context:Context) {
    private val prefs=context.getSharedPreferences("night_hud",0)
    private var strength=prefs.getInt("impactMotion",1).coerceIn(0,2)
    private var lastAmount=0
    private var damage=""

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
        if(!road.duel || unit<=0f || !b.canFitScene(54))return
        val p=road.wild ?: return
        HuntPlate.draw(b,p,x,y,unit,heroX,heroY,reserve=54)
        val flags=p[5]
        val event=flags ushr 24 and 7
        val left=flags ushr 27 and 15
        val flash=flags ushr 6 and 31
        val dealt=flags ushr 11 and 4095
        val critical=flags and 32!=0
        val fire=0xfffed072.toInt()
        val mint=0xff88ffea.toInt()
        val ivory=0xfffff0cf.toInt()
        val rose=0xffff7790.toInt()
        if(flash>0 && dealt>0 && font!=null){
            if(lastAmount!=dealt){
                damage="-$dealt"
                lastAmount=dealt
            }
            val h=unit*if(critical).77f else .58f
            val cx=x+(p[2]/16.0-heroX).toFloat()*unit-font.measureWidth(damage,h)*.5f
            val cy=y+(p[3]/16.0-heroY).toFloat()*unit-unit*(1.1f+(24-flash)*.045f)
            b.text(font,damage,cx+unit*.045f,cy+unit*.055f,h,0xff21192e.toInt())
            b.text(font,damage,cx,cy,h,if(critical)fire else ivory)
        }
        if(left<=0 || event==0)return
        val tone=when(event){1,2->mint;3->rose;5->0xffd5a6ff.toInt();else->fire}
        val reach=(15-left)/15f
        for(i in 0 until 18) {
            val a=i*PI/9
            val q=unit*(.07f-.035f*reach)
            val radius=unit*(.62f+reach*(if(i%3==0)1.25f else .71f))
            val px=x+cos(a).toFloat()*radius
            val py=y+sin(a).toFloat()*radius
            b.rect(px-q,py-q,px+q,py+q,if(i%3==0)ivory else tone)
        }
        if(font!=null){
            val label=when(event){1->"PARRY";2->"EVADE";3->"-1";4->"BLOCK";else->"WARD"}
            val h=unit*.47f
            val l=x-font.measureWidth(label,h)*.5f
            val t=y-unit*(1.9f+reach*.65f)
            b.text(font,label,l+.04f*unit,t+.05f*unit,h,0xff171226.toInt())
            b.text(font,label,l,t,h,tone)
        }
    }
}
