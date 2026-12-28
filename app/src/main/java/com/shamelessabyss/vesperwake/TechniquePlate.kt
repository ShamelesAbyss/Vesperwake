// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.View
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** A still triptych. NightPack owns navigation and speaks the caption.
 * Neither measure, drawing nor step selection performs an atlas bake. */
internal class TechniquePlate(context:Context,private val hero:HeroIdentity?=null):View(context) {
    private val paint=Paint().apply { isFilterBitmap=false }
    private val crop=Rect()
    private val frame=Rect()
    private var leaf:Technique?=null
    private var focus=0
    private var book:Book?=null
    private var pending:Runnable?=null

    init { importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO }

    fun show(item:Int,frames:List<TrailPose>,index:Int) {
        require(index in 0..2 && frames.size==3)
        leaf=Fieldnotes.lessons(item).single { it.frames==frames }
        focus=index
        if(isAttachedToWindow)load()
        invalidate()
    }

    private fun load() {
        if(leaf==null || pending!=null || book!=null)return
        val existing=recent
        if(existing!=null && existing.look==hero?.look) {
            book=existing
            return
        }
        val app=context.applicationContext
        val job=object:Runnable {
            override fun run() {
                val result=runCatching { fit(app,hero) }.getOrNull()
                main.post {
                    if(pending!==this)return@post
                    pending=null
                    book=result
                    if(result==null)visibility=GONE else invalidate()
                }
            }
        }
        pending=job
        worker.execute(job)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        load()
    }

    override fun onDetachedFromWindow() {
        pending?.let { worker.remove(it) }
        pending=null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas:Canvas) {
        val folio=book ?: return
        val art=folio.strips[leaf?.name ?: return] ?: return
        val w=TechniqueInk.W
        val h=TechniqueInk.H
        val scale=minOf(width.toFloat()/(w*3),height.toFloat()/h)
        val cw=(w*scale).toInt()
        val ch=(h*scale).toInt()
        if(cw<1 || ch<1)return
        val start=(width-3*cw)/2
        val top=(height-ch)/2
        for(i in 0..2) {
            val l=start+i*cw
            frame.set(l,top,l+cw,top+ch)
            crop.set(i*w,0,(i+1)*w,h)
            canvas.drawBitmap(if(i==focus)folio.gold else folio.plain,crop,frame,paint)
            canvas.drawBitmap(art,crop,frame,paint)
        }
    }

    private class Book(val look:List<Int>?,val strips:Map<String,Bitmap>,val plain:Bitmap,val gold:Bitmap)
    private companion object {
        private val main=Handler(Looper.getMainLooper())
        private val worker=ThreadPoolExecutor(0,1,6L,TimeUnit.SECONDS,LinkedBlockingQueue<Runnable>()) { task ->
            Thread(task,"Fieldnotes").apply { priority=Thread.NORM_PRIORITY-1 }
        }

        // One published book for the most recent appearance. No Activity,
        // name, UUID, full atlas, or simulation snapshot is retained.
        @Volatile private var recent:Book?=null
        private fun fit(context:Context,hero:HeroIdentity?):Book? {
            recent?.let { if(it.look==hero?.look)return it }
            val base=HeroAtlas.base(context) ?: return null
            val page=IntArray(TrailSheet.WIDTH*TrailSheet.HEIGHT)
            try {
                val dressed=HeroAtlas.dress(base,hero)
                try {
                    dressed.getPixels(page,0,TrailSheet.WIDTH,0,0,dressed.width,dressed.height)
                } finally { if(dressed!==base)dressed.recycle() }
            } finally { base.recycle() }
            TrailSheet.bake(page)
            fun bitmap(pixels:IntArray)=Bitmap.createBitmap(
                pixels,TechniqueInk.STRIP,TechniqueInk.H,Bitmap.Config.ARGB_8888)
            val strips=mutableMapOf<String,Bitmap>()
            for(id in 1..KIT_LAST)for(technique in Fieldnotes.lessons(id)) {
                strips[technique.name]=bitmap(TechniqueInk.figures(page,id,technique.frames))
            }
            return Book(hero?.look?.toList(),strips,bitmap(TechniqueInk.paper(false)),
                bitmap(TechniqueInk.paper(true))).also { recent=it }
        }
    }
}
