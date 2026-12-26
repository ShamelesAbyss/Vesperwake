// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.*

/** Presentation of the last accepted WLD1 hit. No host clock or hit detection. */
internal class HuntReadout {
    private var lastAmount=0
    private var damage=""

    fun draw(b:LumenQuadBatch,font:LumenUiAtlas?,p:IntArray,x:Float,y:Float,
             unit:Float,heroX:Double,heroY:Double) {
        if(p.size!=28 || p[0]!=0x574c4431 || p[14] !in 1..5 || unit<=0f ||
            !unit.isFinite() || !b.canFitScene(54))return
        val socketX=x+(p[2]/16.0-heroX).toFloat()*unit
        val socketY=y+(p[3]/16.0-heroY).toFloat()*unit
        if(!socketX.isFinite() || !socketY.isFinite())return
        HuntPlate.draw(b,p,x,y,unit,heroX,heroY,reserve=54)
        val flags=p[5]
        val event=flags ushr 24 and 7
        val left=flags ushr 27 and 15
        val flash=flags ushr 6 and 31
        val dealt=flags ushr 11 and 4095
        val critical=flags and 32!=0
        val fire=0xffffcc79.toInt()
        val mint=0xff88ffea.toInt()
        val ivory=0xfffff0cf.toInt()
        val defended=left>0 && event!=0
        val tone=when(event){1,2->mint;3->0xffff7790.toInt();5->0xffd5a6ff.toInt();else->fire}
        val reach=(15-left)/15f
        if(defended)for(i in 0 until 18) {
            val a=i*PI/9
            val q=unit*(.07f-.035f*reach)
            val radius=unit*(.62f+reach*(if(i%3==0)1.25f else .71f))
            val px=x+cos(a).toFloat()*radius
            val py=y+sin(a).toFloat()*radius
            b.rect(px-q,py-q,px+q,py+q,if(i%3==0)ivory else tone)
        }
        if(font==null)return
        // The Regent can share the hero's x and land inside the focus bar.
        // Separate the two notices horizontally even when they arrive on the
        // same tick. At contact, leave five tiles clear for the boss silhouette.
        val side=if(socketX<x-.55f*unit)-1 else 1
        if(defended){
            val label=when(event){1->"PARRY";2->"EVADE";3->"-1";4->"BLOCK";else->"WARD"}
            badge(b,font,label,null,tone,x-side*2.5f*unit,y-(1.16f+reach*.4f)*unit,
                -side,unit,.48f)
        }
        if(flash>0 && dealt>0){
            if(lastAmount!=dealt){
                damage="-$dealt"
                lastAmount=dealt
            }
            val split=p[14] in 1..2 && HuntPlate.split(flags)
            val sub=when { split->"SPLIT";critical->"CRIT";else->null }
            val lift=(24-flash).coerceIn(0,23)*.022f
            // Follow a more distant socket without running the badge over
            // its gold strike marker or the opened plate halves.
            val offset=max(2.5f*unit,side*(socketX-x)+1.3f*unit)
            val bottom=min(y-1.16f*unit,socketY-.48f*unit)-lift*unit
            badge(b,font,damage,sub,if(split || critical)fire else ivory,x+side*offset,
                bottom,side,unit,if(critical).62f else .54f)
        }
    }

    // Each notice uses at most 7 solid quads plus one quad per glyph.
    // 18 sparks + 12 defense + 17 damage leave room in the original 54.
    private fun badge(b:LumenQuadBatch,font:LumenUiAtlas,label:String,sub:String?,color:Int,
                      inner:Float,bottom:Float,side:Int,u:Float,em:Float){
        val h=min(em*u,2.04f*u/font.measureWidth(label,1f))
        val labelW=font.measureWidth(label,h)
        val small=.39f*u
        val subW=if(sub!=null)font.measureWidth(sub,small) else 0f
        val width=max(labelW,subW)+.44f*u
        val cx=inner+side*width*.5f
        val l=cx-width*.5f
        val r=cx+width*.5f
        val top=bottom-h-.34f*u-(if(sub!=null)small+.12f*u else 0f)
        val mid=(top+bottom)*.5f
        val q=u*.0625f
        val rim=(color and 0x00ffffff) or 0xc0000000.toInt()
        b.rect(l+q,top,r-q,bottom,rim)
        b.rect(l,top+q,r,bottom-q,rim)
        b.gradient(l+q,top+q,r-q,bottom-q,0xff30213e.toInt(),0xff171128.toInt())
        // Two steps of the inward-pointing tab and a glint.
        val tab=inner-side*q
        b.rect(tab-q,mid-2*q,tab+q,mid+2*q,color)
        b.rect(tab-side*2*q-q,mid-q,tab-side*2*q+q,mid+q,color)
        b.rect(l+2*q,top,l+5*q,top+q,0xfffff0cf.toInt())
        b.text(font,label,cx-labelW*.5f,bottom-h-.17f*u,h,color)
        if(sub!=null)b.text(font,sub,cx-subW*.5f,top+.17f*u,small,0xfffff2dc.toInt())
    }
}
