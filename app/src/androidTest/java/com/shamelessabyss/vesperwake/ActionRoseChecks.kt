// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.content.ContextWrapper
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import kotlin.math.roundToInt

/** The supplied step runs its task on the UI thread and idles before returning,
 * e.g. Instrumentation.runOnMainSync then waitForIdleSync, or Robolectric.
 * This exercise uses a private, disposable preference namespace.
 * No game actions or production stars are read or written. */
internal object ActionRoseChecks {
    fun verify(activity:Activity,step:(Runnable)->Unit) {
        val store="action_rose_test_"+System.nanoTime()
        val context=object:ContextWrapper(activity) {
            override fun getSharedPreferences(name:String,mode:Int)=activity.getSharedPreferences(store,mode)
        }
        val density=context.resources.displayMetrics.density
        fun dp(n:Int)=(n*density).roundToInt()
        val actions=intArrayOf(0,1,2,3,4,5,6,8,9,10,11,12,13,7,-1,22,3)
        var picked=-1
        var dialog:AlertDialog?=null
        fun show(extra:Map<Int,String> = emptyMap(),all:Boolean=false):ViewGroup {
            val page=ActionRose.dialog(context,1,actions,all,false,false,extra) { picked=it }
            dialog=page
            page.show()
            return page.window!!.decorView.findViewById<ViewGroup>(android.R.id.custom).getChildAt(0) as ViewGroup
        }
        fun fit(view:View,w:Int,h:Int) {
            view.measure(View.MeasureSpec.makeMeasureSpec(dp(w),View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(dp(h),View.MeasureSpec.EXACTLY))
            view.layout(0,0,dp(w),dp(h))
        }
        fun find(v:View,name:String):View? {
            if(v.visibility!=View.VISIBLE)return null
            if(v.contentDescription==name)return v
            if(v is ViewGroup)for(i in 0 until v.childCount)find(v.getChildAt(i),name)?.let { return it }
            return null
        }
        fun checkWheel(v:ViewGroup) {
            val wheel=v.getChildAt(0) as ViewGroup
            val hits=mutableListOf<Rect>()
            for(i in 0 until wheel.childCount) {
                val r=Rect()
                wheel.getChildAt(i).getHitRect(r)
                check(r.width()>=dp(48) && r.height()>=dp(48))
                check(r.left>=0 && r.top>=0 && r.right<=wheel.width && r.bottom<=wheel.height)
                check(hits.none { Rect.intersects(it,r) })
                hits.add(r)
            }
            check(hits.size==8)
        }
        try {
            val marks=(ActionRoseArt.CHIME..ActionRoseArt.CUT).toList()
            for((i,id) in marks.withIndex()) {
                val icon=ActionRoseArt.icon(id)
                check(!icon.sameAs(ActionRoseArt.icon(21)) && icon===ActionRoseArt.icon(id))
                for(other in marks.take(i))check(!icon.sameAs(ActionRoseArt.icon(other)))
            }
            val ids=actions.take(13)
            for(i in ids.indices) {
                val icon=ActionRoseArt.icon(ids[i])
                for(j in 0 until i)check(!icon.sameAs(ActionRoseArt.icon(ids[j])))
            }
            lateinit var panel:ViewGroup
            step(Runnable { panel=show() })
            step(Runnable {
                fit(panel,480,226)
                check(find(panel,"Star River")!=null && find(panel,"Star Cabin")!=null)
                check(find(panel,"Star Loft")!=null && find(panel,"Star Journal")!=null)
                if(context.resources.configuration.fontScale<=1.4f) {
                    for(size in intArrayOf(270,320,420)) {
                        fit(panel,size,size)
                        checkWheel(panel)
                    }
                    for(label in listOf("Trail","Grove","Dig","Market","River","Kit"))check(find(panel,label)!=null)
                    check(find(panel,"Grove")!!.isSelected)
                    find(panel,"All actions and favorites")!!.performClick()
                }
                fit(panel,430,420)
                checkNotNull(find(panel,"Star Build")).performClick()
                check(find(panel,"Unstar Build")!=null)
                check(picked==-1)
                dialog!!.dismiss()
            })
            step(Runnable { panel=show(mapOf(21 to "Cut reed",23 to "Take relic",24 to "  ",0 to "Invalid")) })
            step(Runnable {
                val next=panel
                fit(next,360,420)
                if(context.resources.configuration.fontScale<=1.4f) {
                    check(find(next,"Build")!=null && find(next,"Invalid")==null)
                    val stale=checkNotNull(find(next,"Build"))
                    checkNotNull(find(next,"Cut reed")).performClick()
                    check(picked==21 && !dialog!!.isShowing)
                    stale.performClick()
                    check(picked==21)
                } else dialog!!.dismiss()
            })
        } finally {
            step(Runnable { dialog?.dismiss() })
            activity.deleteSharedPreferences(store)
        }
    }
}
