// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import com.shamelessabyss.vesperwake.core.Tile

/** Detached on main. No world, native command, application belt order or Activity overlay. */
internal object HotbarViewChecks {
    fun verify(context:Context) {
        val isolated=object:ContextWrapper(context) {
            override fun getSharedPreferences(name:String?,mode:Int):SharedPreferences =
                baseContext.getSharedPreferences("vesper_detached_belt_probe",MODE_PRIVATE)
        }
        var chosen=Tile.AIR
        var opens=0
        val belt=Hotbar(isolated,{ opens++ }) { chosen=it }
        belt.addCommands(View(isolated),View(isolated),View(isolated))
        val compact=belt.getChildAt(0) as HorizontalScrollView
        val row=compact.getChildAt(0) as LinearLayout
        val edge=kotlin.math.ceil(48*context.resources.displayMetrics.density).toInt()
        fun frame(slots:Int=8) {
            val side=edge+edge/4
            belt.measure(View.MeasureSpec.makeMeasureSpec(slots*side,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(side,View.MeasureSpec.EXACTLY))
            belt.layout(0,0,slots*side,side)
        }
        val stock=Stock(8192,35,17,1,true)
        belt.refresh(stock,Tile.MOSS)
        frame()
        check(row.childCount==9 && row.getChildAt(8).visibility==View.GONE)
        check(row.getChildAt(0).contentDescription.contains("8192 available"))
        check(row.getChildAt(1).isSelected)
        val stone=row.getChildAt(2)
        check(stone.performClick() && chosen==Tile.STONE)
        check(stone.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK,null))
        check(chosen==Tile.STONE && opens==1)
        belt.refresh(stock,Tile.AIR)
        belt.combat(1,12,24)
        val hand=row.getChildAt(4)
        check(hand.contentDescription.contains(kitItemName(1)) && hand.contentDescription.contains("recovering"))
        belt.combat(1,0,24)
        check(!hand.contentDescription.contains("recovering"))
        check(hand.performClick() && chosen==Tile.AIR)
        belt.combat(0,0,0)
        belt.configure(3,70,76,true,true)
        belt.refresh(Stock(),Tile.STONE)
        frame()
        check(compact.width==3*edge && stone.width==edge && compact.alpha in .75f.. .77f)
        check(stone.visibility==View.VISIBLE && stone.isSelected)
        val fold=row.getChildAt(8)
        check(fold.visibility==View.VISIBLE && row.getChildAt(1).visibility==View.GONE)
        check(fold.performClick())
        frame()
        check(row.getChildAt(1).visibility==View.VISIBLE)
        check(!belt.isLayoutRequested)
        belt.configure(3,70,76,true,true)
        check(!belt.isLayoutRequested)
        check(chosen==Tile.AIR && opens==1)

        val prefs=isolated.getSharedPreferences("night_hud",Context.MODE_PRIVATE)
        val key="layout3_0_cover_false_true_false"
        val regular=HudStyle.recommended.copy(belt=76)
        regular.copy(sightline=true).write(prefs,key)
        check(HudStyle.read(prefs,key)==regular.copy(sightline=true))
        check(!HudStyle.read(prefs,key+"_other").sightline)
        regular.write(prefs,key)
        check(HudStyle.read(prefs,key)==regular)
        for(slots in listOf(4,2)) {
            belt.configure(slots)
            belt.refresh(stock,Tile.AIR)
            frame(slots)
            check(hand.left>=compact.scrollX && hand.right<=compact.scrollX+compact.width)
            val last=row.getChildAt(7)
            compact.scrollTo(row.width,0)
            check(last.right==compact.scrollX+compact.width && last.width>=edge)
            belt.refresh(stock,Tile.EARTH)
            frame(slots)
            check(compact.scrollX==0 && row.getChildAt(0).isSelected)
            check((0..7).all { row.getChildAt(it).width>=edge && row.getChildAt(it).visibility==View.VISIBLE })
        }
    }
}
