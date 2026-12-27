// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button

/** Real controls over a detached ARC1 response. No game or profile edits. */
internal object BuildDeskChecks {
    fun verify(owner:Context) {
        val key="board_brush_test_"+System.nanoTime()
        val prefs=owner.getSharedPreferences(key,0)
        val context=object:ContextWrapper(owner) {
            override fun getSharedPreferences(name:String,mode:Int):SharedPreferences =
                if(name=="builder_profiles" || name=="vesper_blueprints_v1")prefs else super.getSharedPreferences(name,mode)
        }
        try {
            // The general paint preference must never spend or lift a board.
            prefs.edit().putBoolean("paint_cover",true).putBoolean("paint_open",true).apply()
            val sent=mutableListOf<IntArray>()
            val desk=BuildDesk(context,{a,edits->check(a.revision==374);sent.add(edits)},listOf(MasonFolioChecks.example(0,1))){}
            val d=context.resources.displayMetrics.density
            fun layout(){
                val w=(320*d).toInt()
                val h=(620*d).toInt()
                desk.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
                desk.layout(0,0,w,h)
            }
            fun show(marks:Map<Int,Int> = emptyMap(),supported:Boolean=true,bank:Boolean=false){
                val site=BuildWindow.read { page->
                    BuildWindowChecks.frame(page,8,marks)?.apply{if(!supported && page==112)this[12]=0
                        if(bank && page==112){this[13]=0x46495431;this[14]=8}
                        if(bank && page==203)for(i in 3..27)this[i]=3
                    }
                }
                desk.refresh(checkNotNull(site),"")
                layout()
            }
            fun nodes(v:View):Sequence<View> = sequence {
                if(v.visibility==View.VISIBLE) {
                    yield(v)
                    if(v is ViewGroup)for(j in 0 until v.childCount)yieldAll(nodes(v.getChildAt(j)))
                }
            }
            fun button(name:String)=nodes(desk).filterIsInstance<Button>().firstOrNull{it.text.toString()==name}
            fun click(name:String) {
                val b=checkNotNull(button(name)){name}
                check(b.isEnabled && b.performClick()){name}
                layout()
            }
            show(supported=false)
            check(button("Platform 8")==null && button("Lift platform")==null)
            show()
            val canvas=nodes(desk).filterIsInstance<BuildCanvas>().single()
            fun touch(action:Int,x:Int,y:Int){
                val u=minOf((canvas.width-10*d)/25,(canvas.height-10*d)/21)
                val e=MotionEvent.obtain(10,40,action,canvas.width*.5f+x*u,canvas.height*.5f+y*u,0)
                try { check(canvas.dispatchTouchEvent(e)) } finally { e.recycle() }
            }
            fun edit(op:Int,x:Int,y:Int)=(op shl 10) or ((10+y)*25+12+x)
            click("Platform 8")
            click("Stairs")
            touch(MotionEvent.ACTION_DOWN,-3,2)
            touch(MotionEvent.ACTION_MOVE,2,0)
            check(button("Set 6")!=null)
            touch(MotionEvent.ACTION_CANCEL,2,0)
            check(button("Set")?.isEnabled==false && sent.isEmpty())
            touch(MotionEvent.ACTION_DOWN,-3,2)
            touch(MotionEvent.ACTION_UP,2,0)
            check(sent.isEmpty())
            click("Set 6")
            check(sent.single().contentEquals(IntArray(6){edit(9,it-3,2-it/2)}))
            show()
            click("Bridge")
            touch(MotionEvent.ACTION_DOWN,-2,1)
            touch(MotionEvent.ACTION_MOVE,3,1)
            touch(MotionEvent.ACTION_UP,0,1)
            click("Set 3")
            check(sent.last().contentEquals(IntArray(3){edit(9,it-2,1)}))
            show(mapOf(287 to 8))
            click("Lift platform")
            touch(MotionEvent.ACTION_DOWN,0,1)
            touch(MotionEvent.ACTION_UP,0,1)
            check(sent.size==2 && canvas.contentDescription.contains("Lift platform"))
            click("Return 1")
            check(sent.size==3 && sent.last().single()==edit(10,0,1))
            show()
            click("Platform 8")
            click("Bridge")
            click("Start here")
            click("→")
            click("→")
            click("Set 3")
            check(sent.last().contentEquals(IntArray(3){edit(9,it,1)}))
            show()
            click("Stairs")
            touch(MotionEvent.ACTION_DOWN,-5,2)
            touch(MotionEvent.ACTION_UP,4,-2)
            check(button("Set 8")!=null)
            click("Save span")
            click("Aim once")
            click("Mirror")
            check(button("Set 8")!=null && sent.size==4)
            show(bank=true)
            click("Plans")
            click("Fit here")
            check(sent.size==4) // preview only, even when paint-on-release is active
            click("Set 8")
            check(sent.size==5 && sent.last().all { it ushr 10==6 })
        }finally {owner.deleteSharedPreferences(key)}
    }
}
