// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.app.Activity
import android.graphics.Canvas
import com.shamelessabyss.vesperwake.core.restore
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
    private val hook:Button, private val mount:Button, private val ward:Button, private val interact:Button,
    private val tools:List<Button>,private val cursor:AureliaCursor,
    private val changed:(NightLayout)->Unit):ViewGroup(context) {
    private val density=resources.displayMetrics.density
    private val prefs=context.getSharedPreferences("night_hud",0)
    private var mirror=false
    private var key=""
    private var defaults:NightLayout?=null
    private val health=AureliaHud()
    private val weapons=intArrayOf(1,2,13,14,15,16,23,26,27,28)
    private var shownKit=-1
    private var opacity=100

    fun editor(activity:Activity)=editAurelia(activity,this,prefs,key,checkNotNull(defaults),
        checkNotNull(deckBounds),opacity)
    fun combat(road:WaterRoad?,resolve:Int) {
        tools[0].isActivated=cursor.smart
        tools[1].isActivated=cursor.fire
        tools[2].isActivated=cursor.locked
        if(health.update(road,resolve))invalidate()
        val state=road?.scenery
        val worn=state?.worn ?: 0
        if(shownKit!=worn){
            shownKit=worn
            use.background.level=weapons.firstOrNull { worn.hasKit(it) } ?: 0
        }
        val casting=road?.duel==true
        val label=if(casting)state?.skillName ?: "Hunt skill" else "Hook"
        if(hook.contentDescription!=label){
            hook.contentDescription=label
            hook.tooltipText=label
        }
        hook.background.level=if(casting)state?.skillKind?.takeIf{it in 1..11} ?: 12 else 0
        hook.isActivated=if(casting)state?.skillReady==true else state?.hooked==true
        hook.alpha=opacity/100f*(if(casting && !hook.isActivated).58f else 1f)
        mount.isActivated=state?.riding==true
        ward.isActivated=(state?.ward ?: 0)>0
        guard.isActivated=(state?.guarding ?: 0)>0
        mount.alpha=opacity/100f*(if(state?.hasStag==true)1f else .65f)
        guard.alpha=opacity/100f*(if(!guard.isActivated && (state?.guardRest ?: 0)>0).58f else 1f)
    }
    override fun dispatchDraw(canvas:Canvas) {
        deckBounds?.let { health.draw(canvas,it) }
        super.dispatchDraw(canvas)
    }
    private var deckBounds:NightLayout?=null
    init {
        setMotionEventSplittingEnabled(true)
        importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
        for(v in listOf(portrait,tray,survey,pack,pause,jump,use,guard,hook,mount,ward,interact)+tools) addView(v)
    }
    fun update(mirrored:Boolean) { mirror=mirrored; requestLayout() }
    fun refreshHero(identity:HeroIdentity?) {
        portrait.show(identity)
        portrait.contentDescription="Equipment · "+(identity?.name ?: "Surveyor")
    }
    override fun onMeasure(w:Int,h:Int) {
        val wide=MeasureSpec.getSize(w)>=600*density
        val suffix=if(wide)"wide" else "cover"
        val spec=nightLayout(MeasureSpec.getSize(w),MeasureSpec.getSize(h),density,
            prefs.getBoolean("lower_$suffix",false),mirror,prefs.getInt("scale_$suffix",100))
        defaults=spec
        cursor.pane(suffix)
        key="layout3_${cursor.profile}_${suffix}_${mirror}_${spec.upper}_${spec.width>spec.height}"
        opacity=prefs.getInt(key+"_opacity",100).coerceIn(35,100)
        val bounds=spec.restore(prefs.getString(key,null),kotlin.math.ceil(48*density).toInt())
        val hidden=prefs.getInt(key+"_hidden",0)
        deckBounds=bounds
        for(i in 0 until childCount) {
            val box=bounds.boxes[i]
            if(i>=12)getChildAt(i).visibility=if(box.w==0 || hidden and (1 shl i)!=0) INVISIBLE else VISIBLE
            if(i>=2)getChildAt(i).alpha=opacity/100f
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
