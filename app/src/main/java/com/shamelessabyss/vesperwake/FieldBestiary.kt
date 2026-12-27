// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/** A disclosure inside the paused report, never another modal or save.
 * The frame clock belongs only to the selected illustration. */
internal class FieldBestiary(private val host:Activity,report:FieldReading,road:WaterRoad?):LinearLayout(host) {
    private val studies=FieldStudy.sightings(report,road)
    private var index=0
    private val sheet=LinearLayout(host).apply {
        orientation=VERTICAL
        background=VesperSurface(host,VesperSurface.Kind.PAGE)
        setPadding(dp(8),dp(5),dp(8),dp(7))
        visibility=GONE
    }

    private fun dp(n:Int)=(n*resources.displayMetrics.density).roundToInt()
    private fun key(caption:String,press:()->Unit)=Button(host).apply {
        text=caption
        isAllCaps=false
        setSingleLine(false)
        ellipsize=null
        textSize=14f
        minWidth=dp(48)
        minimumWidth=dp(48)
        minHeight=dp(48)
        setPadding(dp(4),0,dp(4),0)
        FieldworkSkin.craftButton(this,false,menuTone=true)
        setTextColor(FieldworkSkin.title)
        setOnClickListener { if(it.isAttachedToWindow && it.isShown)press() }
    }
    private fun label(caption:String)=TextView(host).apply {
        text=caption
        textSize=15f
        setPadding(dp(4),dp(3),dp(4),dp(3))
        setTextColor(FieldworkSkin.title)
    }
    private fun title()=when {
        sheet.visibility==VISIBLE->"Close bestiary"
        studies.isEmpty()->"Bestiary   ·   Find wildlife"
        studies.size==1->"Bestiary   ·   "+studies[0].name
        else->"Bestiary   ·   ${studies.size} species"
    }
    private val toggle=key(title()) { togglePage() }

    init {
        orientation=VERTICAL
        addView(toggle,LayoutParams(-1,-2))
        addView(sheet,LayoutParams(-1,-2))
    }

    private fun togglePage() {
        if(sheet.visibility==VISIBLE) {
            sheet.visibility=GONE
            sheet.removeAllViews()
        } else {
            sheet.visibility=VISIBLE
            select(index)
            // On landscape phones the sticky Pack controls can leave only
            // a sliver of the first study visible. Lift its header and art.
            sheet.post {
                if(sheet.isAttachedToWindow && sheet.isShown && sheet.childCount>1) {
                    val bottom=minOf(sheet.height,sheet.getChildAt(1).bottom)
                    sheet.requestRectangleOnScreen(Rect(0,0,sheet.width,bottom),true)
                }
            }
        }
        toggle.text=title()
    }

    private fun select(at:Int) {
        sheet.removeAllViews()
        if(studies.isEmpty()) {
            sheet.addView(label("Look for an animal on Trail. Open the report again after you see it move or feed. Settled families also appear here."))
            return
        }
        index=Math.floorMod(at,studies.size)
        val study=studies[index]
        val bar=LinearLayout(host).apply {
            gravity=Gravity.CENTER_VERTICAL
            fun turn(step:Int,name:String) {
                addView(key(if(step<0)"‹" else "›"){ select(index+step) }.apply {
                    contentDescription=name+" species"
                    textSize=24f
                },LayoutParams(dp(48),-2))
            }
            if(studies.size>1)turn(-1,"Previous")
            addView(label(study.name).apply {
                FieldworkSkin.heading(this)
                gravity=Gravity.CENTER
                accessibilityLiveRegion=ACCESSIBILITY_LIVE_REGION_POLITE
                if(android.os.Build.VERSION.SDK_INT>=28)isAccessibilityHeading=true
            },LayoutParams(0,-2,1f))
            if(studies.size>1)turn(1,"Next")
        }
        sheet.addView(bar,LayoutParams(-1,-2))
        StudyClip.read(study.kind){ host.assets.open(StudyClip.ASSET) }?.let { clip ->
            val motion=ValueAnimator.areAnimatorsEnabled() && !ControlStore(host).read().reduceWeatherMotion
            sheet.addView(StudyPlate(host,clip,study.medium,motion),LayoutParams(-1,dp(112)))
        }
        val number=if(studies.size==1)"" else "   ·   ${index+1} of ${studies.size}"
        sheet.addView(label(study.medium+" study"+number).apply {
            gravity=Gravity.CENTER
            setTextColor(FieldworkSkin.seaGlass)
        })
        sheet.addView(label(study.evidence.joinToString("\n")),LayoutParams(-1,-2))
    }
}

/** The scenery is an illustration, never a second world sample. Preserve
 * every Foundry pivot and frame delay, with one integer scale per loop. */
internal class StudyPlate(context:Context,clip:StudyClip,private val medium:String,private val motion:Boolean):View(context) {
    private val loop=clip
    private val images=clip.frames.map { frame ->
        Bitmap.createBitmap(frame.pixels,frame.width,frame.height,Bitmap.Config.ARGB_8888)
    }
    private var stage:Bitmap?=null
    private val brush=Paint().apply { isFilterBitmap=false }
    private val dst=Rect()
    private val born=SystemClock.uptimeMillis()

    init { importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
        // Preserve square pixels and the crescent through a Fold resize.
        if(w<=0 || h<=0)return
        val cols=(w*56/h).coerceIn(64,512)
        if(stage?.width!=cols)stage=backdrop(cols)
    }

    override fun onDraw(canvas:Canvas) {
        val scene=stage ?: return
        val play=motion && ValueAnimator.areAnimatorsEnabled() && isShown && windowVisibility==VISIBLE
        val elapsed=if(play)SystemClock.uptimeMillis()-born else 0L
        val i=loop.index(elapsed)
        val pose=loop.frames[i]
        dst.set(0,0,width,height)
        canvas.drawBitmap(scene,null,dst,brush)
        val unit=minOf(width*8/(10*loop.width),height*7/(10*loop.height)).coerceAtLeast(1)
        val x=(width-unit*loop.width)/2-unit*(loop.left+pose.ox)
        val base=if(medium=="Ground")minOf(height*47/56-unit*loop.contact,height-unit*loop.height) else (height-unit*loop.height)/2
        val y=base-unit*(loop.top+pose.oy)
        dst.set(x,y,x+unit*pose.width,y+unit*pose.height)
        canvas.drawBitmap(images[i],null,dst,brush)
        if(play)postInvalidateDelayed((pose.until-elapsed%loop.period).coerceAtLeast(16))
    }

    private fun backdrop(w:Int):Bitmap {
        val water=medium=="Water"
        val air=medium=="Air"
        val h=56
        val px=IntArray(w*h)
        fun dot(x:Int,y:Int,c:Int) { if(x in 0 until w && y in 0 until h)px[y*w+x]=c }
        fun ridge(x:Int,n:Int)=kotlin.math.abs((x+n/2)%n-n/2)
        for(y in 0 until h)for(x in 0 until w) {
            val dx=kotlin.math.abs(x-w/2)
            val glow=(44-dx-kotlin.math.abs(y-28)/2).coerceAtLeast(0)
            val light=(if(water)h-y else y)*3/5+glow/2
            px[y*w+x]=when {
                water->0xff0f1a34.toInt()+light*0x10202
                air->0xff261c40.toInt()+light*0x30202
                else->0xff111935.toInt()+light*0x10202+glow*0x010101
            }
        }
        for(i in 0..w/3) {
            val x=(i*79+13+i/3*29)%w
            val y=(i*i*7+i*15+4)%38
            if(kotlin.math.abs(x-w/2)<22)continue
            dot(x,y,if(i%4==0)0xffffcf8c.toInt() else 0xff7695bc.toInt())
            if(i%11==0) {
                dot(x-1,y,0xff9d95a5.toInt());dot(x+1,y,0xff9d95a5.toInt())
                dot(x,y-1,0xffdacabf.toInt());dot(x,y+1,0xffdacabf.toInt())
            }
        }
        if(!water)for(y in -6..6)for(x in -6..6)
            if(x*x+y*y<=36 && (x-3)*(x-3)+(y+2)*(y+2)>28)dot(w/6+x,13+y,0xffffda9a.toInt())
        for(x in 0 until w) {
            val bank=if(air)51 else 47
            val horizon=(21-kotlin.math.abs(x-w/2)).coerceAtLeast(0)
            val far=bank-10+ridge(x,29)/2-ridge(x,69)/4+horizon/2
            for(y in far until h)dot(x,y,if(water)0xff173451.toInt() else 0xff393654.toInt())
            val near=bank-5+ridge(x+12,39)/3-ridge(x,54)/5+horizon/2
            for(y in near until h)dot(x,y,0xff20233e.toInt())
            if(!air) {
                for(y in bank until h)dot(x,y,0xff11162d.toInt())
                dot(x,bank,if(x%7==0)0xff95b694.toInt() else 0xff43636a.toInt())
                if(!water && kotlin.math.abs(x-w/2)<12)dot(x,bank,0xff271934.toInt())
                if(x%9==0 && kotlin.math.abs(x-w/2)>28) {
                    val rise=5+(x*7)%11
                    for(d in 0..rise) {
                        dot(x+d/5,bank-d,0xff49847c.toInt())
                        if(d%4==0)dot(x+d/5-1,bank-d-1,0xff73ab97.toInt())
                    }
                    dot(x+rise/5,bank-rise-1,if(water)0xff82dfda.toInt() else 0xffffc470.toInt())
                }
            }
        }
        return Bitmap.createBitmap(px,w,h,Bitmap.Config.ARGB_8888)
    }
}
