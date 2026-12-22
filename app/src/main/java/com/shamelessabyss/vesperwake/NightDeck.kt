// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import com.shamelessabyss.vesperwake.core.NightLayout
import com.shamelessabyss.vesperwake.core.nightLayout

/** Local coordinates already exclude cutouts, the folding hinge and gesture insets.
 * Empty space is never clickable. Android splits each pointer between its actual
 * child and the Field underneath. LUMEN receives these same measured bounds. */
internal class NightDeck(context:Context,private val portrait:HeroPreview,private val tray:Hotbar,
    private val survey:Button,private val pack:Button,private val pause:Button,
    private val jump:Button,private val use:Button,private val guard:Button,
    private val changed:(NightLayout)->Unit):ViewGroup(context) {
    private val density=resources.displayMetrics.density
    private val prefs=context.getSharedPreferences("night_hud",0)
    private var mirror=false
    private var deckBounds:NightLayout?=null
    init {
        setMotionEventSplittingEnabled(true)
        importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
        for(v in listOf(portrait,tray,survey,pack,pause,jump,use,guard)) addView(v)
    }
    fun update(mirrored:Boolean) { mirror=mirrored; requestLayout() }
    fun refreshHero(identity:HeroIdentity?) {
        portrait.show(identity)
        portrait.contentDescription="Equipment · "+(identity?.name ?: "Surveyor")
    }
    override fun onMeasure(w:Int,h:Int) {
        val wide=MeasureSpec.getSize(w)>=600*density
        val suffix=if(wide)"wide" else "cover"
        val bounds=nightLayout(MeasureSpec.getSize(w),MeasureSpec.getSize(h),density,
            prefs.getBoolean("lower_$suffix",false),mirror,prefs.getInt("scale_$suffix",100))
        deckBounds=bounds
        for(i in 0 until childCount) {
            val box=bounds.boxes[i]
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(box.w,MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(box.h,MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(bounds.width,bounds.height)
    }
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
        val bounds=deckBounds ?: return
        for(i in 0 until childCount) {
            val box=bounds.boxes[i]
            getChildAt(i).layout(box.x,box.y,box.x+box.w,box.y+box.h)
        }
        this.changed(bounds)
    }
}
