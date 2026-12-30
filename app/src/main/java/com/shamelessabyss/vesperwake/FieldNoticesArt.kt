// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import com.shamelessabyss.vesperwake.core.NightBox
import com.shamelessabyss.vesperwake.core.NightLayout
import com.shamelessabyss.vesperwake.core.overlaps
import kotlin.math.ceil
import kotlin.math.roundToInt

/** One floating seal. Keep every active socket free, including custom positions
 * and the maximum possible extent of the life plaque alongside the portrait. */
internal fun NightLayout.noticeSpace(w:Int,h:Int,scene:FieldNoticeSpace?=null):NightBox? {
    if(boxes.isEmpty() || w<=0 || h<=0 || scene?.matches(this)==false)return null
    val gap=maxOf(2,unit/12)
    val head=boxes.first()
    val life=NightBox(head.x,head.y,head.w+ceil(unit*3.65).toInt(),head.h)
    val taken=boxes.filterTo(ArrayList()) { it.w>0 && it.h>0 }
    taken.add(life)
    sightline?.let { taken.add(it) }
    scene?.addTo(taken)
    val rows=(listOf(gap)+taken.map { it.y+it.h+gap }).distinct().sorted()
    val mid=(width-w)/2
    for(y in rows) {
        if(y+h>height*2/5)break
        val row=taken.filter { it.y<y+h && y<it.y+it.h }
        var best:NightBox?=null
        for(x in listOf(mid,gap,width-w-gap)+row.flatMap { listOf(it.x+it.w+gap,it.x-w-gap) }) {
            if(x<gap || x+w>width-gap)continue
            val box=NightBox(x,y,w,h)
            if(row.none { it.overlaps(box) } && (best==null || kotlin.math.abs(x-mid)<kotlin.math.abs(best.x-mid)))
                best=box
        }
        if(best!=null)return best
    }
    // A narrow screen can need the window for a notice. Never lose it.
    return if(sightline!=null)copy(sightline=null).noticeSpace(w,h,scene) else null
}

internal class FieldNoticesArt {
    private val brush=Paint().apply { isFilterBitmap=false }
    private val face=Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface=Typeface.create("serif",Typeface.BOLD) }
    private var prior:NightLayout?=null
    private var last:FieldLabel?=null
    private var scale=0f
    private var room:NightBox?=null
    private var revision=-1L
    private val icons=mutableMapOf<FieldItem,Bitmap>()
    private val target=Rect()

    fun draw(c:Canvas,deck:NightLayout,line:FieldLabel,d:Float,font:Float,opacity:Float,lift:Float,
             scene:FieldNoticeSpace):NightBox? {
        if(!scene.matches(deck))return null
        val side=(22*d).roundToInt()
        val gap=(8*d).roundToInt()
        // A moving aim caption should only dislodge a seal when they intersect.
        val blocked=revision!=scene.revision && room?.let(scene::blocks)!=false
        revision=scene.revision
        if(deck!==prior || line!==last || scale!=font || blocked) {
            last=line
            prior=deck
            scale=font
            val base=(15*d*font.coerceIn(1f,1.65f)).roundToInt()
            val min=(13*d).roundToInt().coerceAtLeast(1)
            for(size in base downTo min step maxOf(1,d.roundToInt())) {
                face.textSize=size.toFloat()
                val w=ceil(face.measureText(line.text)).toInt()+side+gap*4
                val h=maxOf(side,ceil(face.descent()-face.ascent()).toInt())+gap*2
                room=deck.noticeSpace(w,h,scene)
                if(room!=null)break
            }
        }
        val area=room ?: return null
        val w=area.w.toFloat()
        val h=area.h.toFloat()
        val u=d.coerceAtLeast(1f)
        val alpha=(opacity*255).roundToInt()
        // Counterstep corners, a gilded lower rim and a violet glass inset.
        fun rim(p:Float,color:Int) {
            brush.color=color
            brush.alpha=alpha
            c.drawRect(p,p+5*u,w-p,h-p-5*u,brush)
            c.drawRect(p+2*u,p+2*u,w-p-2*u,h-p-2*u,brush)
            c.drawRect(p+5*u,p,w-p-5*u,h-p,brush)
        }
        c.save()
        c.translate(area.x.toFloat(),area.y.toFloat())
        rim(0f,0xff16112c.toInt())
        rim(u,0xffeeb261.toInt())
        rim(2*u,0xff413259.toInt())
        rim(3*u,0xff201937.toInt())
        brush.color=0xffffe5b3.toInt()
        brush.alpha=alpha
        c.drawRect(8*u,u,w-8*u,2*u,brush)
        val icon=icons.getOrPut(line.item) { badge(line.item) }
        val top=(area.h-side)/2
        target.set(gap,top,gap+side,top+side)
        c.drawBitmap(icon,null,target,brush)
        val x=w-gap*1.25f
        for(i in -2..2) {
            val half=(2.5f-kotlin.math.abs(i))*u
            c.drawRect(x-half,h/2+(i-.5f)*u,x+half,h/2+(i+.5f)*u,brush)
        }
        face.color=if(line.count>0)0xffb1f7de.toInt() else 0xffffe1aa.toInt()
        face.alpha=alpha
        c.drawText(line.text,(gap*2+side).toFloat(),(h-face.ascent()-face.descent())*.5f+2*d*lift*lift,face)
        c.restore()
        return area
    }

    /** Twelve-pixel miniatures. A starlit coin has a square hole to distinguish
     * currency from the copper vein, even without the colour contrast. */
    private fun badge(item:FieldItem):Bitmap {
        val px=IntArray(144)
        val end=0xffffedd5.toInt()
        val dark=0xff372446.toInt()
        fun box(x:Int,y:Int,w:Int,h:Int,color:Int) {
            for(j in y until y+h)for(i in x until x+w)px[12*j+i]=color
        }
        val amber=0xffefae61.toInt()
        val sea=0xff6aeac3.toInt()
        val light=0xffb7d5e7.toInt()
        val glint=0xfffde690.toInt()
        when(item) {
            FieldItem.COINS -> {
                box(1,3,10,6,amber);box(3,1,6,10,amber)
                box(2,2,8,8,0xffcf6b40.toInt());box(3,2,6,6,amber)
                box(5,5,3,3,dark);box(3,2,4,1,end);box(2,3,1,3,glint)
            }
            FieldItem.TIMBER -> {
                for(i in 0..4) {
                    box(2+i,5-i,5,6,0xffa45842.toInt())
                    box(2+i,5-i,2,2,amber)
                }
                box(1,6,6,4,amber);box(2,5,4,6,amber)
                box(3,7,2,2,0xff824049.toInt());box(2,5,3,1,end)
            }
            FieldItem.EARTH -> {
                // An ochre cutaway with two strata and a glint of flint.
                box(1,3,10,6,dark);box(2,2,8,8,dark)
                box(2,3,8,5,0xff99524a.toInt());box(3,7,5,2,0xff713f44.toInt())
                box(1,3,9,2,0xffd68654.toInt());box(3,2,5,1,amber)
                box(2,3,2,1,end);box(6,5,3,1,0xffbb6851.toInt())
                box(3,6,2,1,glint);box(7,7,2,1,0xffd68654.toInt())
            }
            FieldItem.MOSS -> {
                box(2,7,8,3,0xff48866b.toInt());box(5,4,2,6,sea)
                box(1,4,3,3,sea);box(3,5,2,3,sea)
                box(7,2,4,3,sea);box(6,3,3,3,sea)
                box(1,3,2,1,glint);box(8,2,2,1,end)
            }
            FieldItem.LUMEN -> {
                for(i in 0..4) {
                    box(5-i,1+i,2+i*2,10-2*i,0xffac67db.toInt())
                    box(5-i,1+i,1,2,0xffefbeff.toInt())
                }
                box(5,4,2,4,end);box(4,5,4,2,end)
            }
            FieldItem.PICK -> {
                for(i in 0..8)box(1+i,9-i,2,2,amber)
                for(i in 0..5)box(i+4,i+1,2,2,light)
                box(2,1,4,1,end);box(10,6,1,3,end)
            }
            FieldItem.SHELTER -> {
                box(2,5,8,6,amber);box(5,7,2,4,dark);box(8,1,2,4,light)
                for(i in 0..4)box(5-i,1+i,2+2*i,2,0xffe27163.toInt())
                box(5,1,2,1,end)
            }
            FieldItem.RECIPE -> {
                box(2,2,8,9,amber);box(1,1,10,3,glint)
                box(3,5,5,1,dark);box(3,7,3,1,dark);box(7,8,3,3,sea)
            }
            FieldItem.FULL -> {
                box(2,4,8,7,amber);box(4,2,4,2,amber);box(5,4,2,4,dark);box(5,9,2,1,dark)
            }
            FieldItem.FLINT -> {
                for(i in 0..3)box(7-i,1+i*2,3+i,3,0xff8671a9.toInt())
                box(3,7,6,3,0xff635582.toInt());box(6,3,2,3,light)
                box(4,5,2,3,light);box(7,1,2,2,end);box(3,8,2,1,end)
            }
            else -> {
                val vein=when(item) {
                    FieldItem.STONE -> 0xff9d9bbf.toInt()
                    FieldItem.COPPER -> 0xfff38e55.toInt()
                    else -> light
                }
                box(1,5,9,4,0xff58435f.toInt());box(3,3,6,7,0xff58435f.toInt())
                box(2,4,8,3,vein);box(4,2,5,5,vein);box(7,5,4,3,vein)
                box(3,4,2,1,end);box(5,2,3,1,end)
                if(item==FieldItem.COPPER) {
                    box(6,5,2,3,dark);box(7,5,2,2,glint)
                } else if(item==FieldItem.IRON) {
                    box(4,4,5,2,0xff697f9e.toInt());box(4,6,2,3,0xff697f9e.toInt())
                    box(6,3,3,1,end);box(8,6,2,2,end)
                }
            }
        }
        return Bitmap.createBitmap(px,12,12,Bitmap.Config.ARGB_8888)
    }
}
