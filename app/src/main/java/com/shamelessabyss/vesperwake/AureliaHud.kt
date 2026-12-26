// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import com.shamelessabyss.vesperwake.core.NightLayout
import com.shamelessabyss.vesperwake.core.NightBox
import com.shamelessabyss.vesperwake.core.overlaps

/** Android deck decoration only. Values come from the last presented Rust frame. */
internal class AureliaHud {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface=Typeface.create("serif",Typeface.BOLD)
        textAlign=Paint.Align.CENTER
    }
    private val rim=Path()
    private val gold=0xffffcc79.toInt()
    private val pearl=0xffffebc6.toInt()
    private val ruby=0xffdf344b.toInt()
    private val shade=0xf021182f.toInt()
    private var life=-1
    private var hearts=3
    private var value=""
    private var name=""
    private var hp=-1
    private var max=0
    private var count=""
    private var cue=""
    private var phase=-1
    private var effect=-1
    private var bossId=-1
    private var contact=0
    private var focus=-1
    private var ready=false
    private var ability=0
    private var windup=0

    fun update(road:WaterRoad?,resolve:Int):Boolean {
        val w=road?.wild?.takeIf { road.duel }
        val field=road?.roots?.takeIf { it.open }
        val n=w?.get(16) ?: field?.p?.get(7) ?: resolve
        val next=w?.get(14) ?: 0
        val current=w?.get(12) ?: 0
        val total=w?.get(4) ?: 0
        val id=w?.get(11) ?: 0
        val attack=w?.get(19) ?: 0
        val flags=w?.get(5) ?: 0
        val damage=if((flags ushr 6 and 31)>0)flags ushr 11 and 4095 else 0
        val feedback=(damage shl 4) or (flags ushr 2 and 12) or (flags and 1) or (flags ushr 2 and 2)
        val skill=road?.scenery
        val focusStep=if(next in 1..3)((skill?.focusWord ?: 0) and 255)/4 else -1
        val remaining=if(next==1 && w!=null && w[6]>0)(60*w[15]/w[6]).coerceIn(0,60) else 0
        val redraw=windup!=remaining || focus!=focusStep
        windup=remaining
        focus=focusStep
        val slots=when {
            w!=null -> maxOf(5,n,if(bossId==id)hearts else 0)
            field!=null -> 5
            else -> 3
        }
        val lit=if(field!=null)(n+19)/20 else n
        val label=if(w!=null || field!=null)"Life " else "Resolve "
        val canCast=w!=null && skill?.skillReady==true
        val kind=if(w==null)0 else skill?.skillKind ?: 0
        if(ready==canCast && ability==kind && contact==feedback && phase==next && bossId==id && hp==current && max==total && effect==attack &&
            life==lit && hearts==slots && value.startsWith(label) && value.endsWith(" $n"))return redraw
        ready=canCast;ability=kind
        bossId=id;phase=next;hp=current;max=total;effect=attack
        life=lit;hearts=slots;value=label+n
        name=if(w!=null)road.boss() else ""
        contact=feedback
        count=when {
            damage>0 && flags and 32!=0 -> "$hp / $max   Crit -$damage"
            damage>0 -> "$hp / $max   -$damage"
            else -> "$hp / $max"
        }
        cue=when(next) {
            1 -> {
                val threat=if(attack==2 && id==1)"Thorn Lash" else road?.attack().orEmpty()
                when {
                    flags and 8!=0 -> "Shell cracked   /   Block or dodge"
                    canCast && flags and 1!=0 -> "$threat   /   "+skill?.skillName.orEmpty()
                    else -> "$threat   /   Block or evade"
                }
            }
            2 -> "Guard raised   |   Hold position"
            3 -> when {
                kind in 7..11 && canCast -> "Return   |   "+skill?.skillName.orEmpty()
                flags and 16!=0 && flags and 1!=0 -> "Stagger   |   Strike now"
                flags and 1!=0 -> "Opening   |   Aim and strike"
                else -> "Recovering   |   Reposition"
            }
            4 -> "Victory   |   Approach the relic"
            5 -> "Fallen   |   Regroup"
            else -> ""
        }
        return true
    }
    private fun plaque(c:Canvas,x:Float,y:Float,w:Float,h:Float,d:Float) {
        val s=minOf(h*.17f,w*.09f)
        rim.rewind()
        rim.moveTo(x+s,y);rim.lineTo(x+w-s,y)
        rim.lineTo(x+w-s,y+s*.45f);rim.lineTo(x+w,y+s)
        rim.lineTo(x+w,y+h-s);rim.lineTo(x+w-s,y+h-s*.45f)
        rim.lineTo(x+w-s,y+h);rim.lineTo(x+s,y+h)
        rim.lineTo(x+s,y+h-s*.45f);rim.lineTo(x,y+h-s)
        rim.lineTo(x,y+s);rim.lineTo(x+s,y+s*.45f);rim.close()
        paint.style=Paint.Style.FILL;paint.color=shade;c.drawPath(rim,paint)
        paint.style=Paint.Style.STROKE;paint.strokeWidth=d*1.3f;paint.color=gold;c.drawPath(rim,paint)
        paint.style=Paint.Style.FILL
    }
    private fun text(c:Canvas,label:String,x:Float,y:Float,w:Float,h:Float,color:Int) {
        if(w<=0)return
        paint.color=color;paint.textSize=h
        paint.textSize=h*minOf(1f,w/paint.measureText(label).coerceAtLeast(1f))
        c.drawText(label,x,y-(paint.ascent()+paint.descent())*.5f,paint)
    }
    private fun heart(c:Canvas,x:Float,y:Float,s:Float,lit:Boolean) {
        val u=s/9
        paint.color=if(lit)ruby else 0xff553849.toInt()
        c.drawRect(x,y+u,x+s,y+4*u,paint)
        c.drawRect(x+u,y,x+4*u,y+u,paint)
        c.drawRect(x+5*u,y,x+8*u,y+u,paint)
        for(i in 1..4)c.drawRect(x+i*u,y+(3+i)*u,x+s-i*u,y+(4+i)*u,paint)
        if(lit){
            paint.color=0xffff9d7a.toInt()
            c.drawRect(x+u,y+u,x+4*u,y+2*u,paint)
            c.drawRect(x+u,y+2*u,x+2*u,y+3*u,paint)
        }
    }
    fun draw(c:Canvas,deck:NightLayout) {
        val a=deck.boxes[0]
        val u=deck.unit.toFloat()
        val d=u/48f
        val start=(a.x+a.w).toFloat()
        val end=deck.boxes.drop(1).filter { it.x>=start && it.y<u && it.y+it.h>0 }
            .minOfOrNull { it.x }?.toFloat() ?: deck.width.toFloat()
        val space=(end-start-6*d).coerceAtLeast(0f)
        val left=minOf(space*(if(phase>0).38f else 1f),3.65f*u)
        val y=a.y+.5f*a.h
        val h=.67f*a.h
        val tag=NightBox(start.toInt(),(y-h/2).toInt(),left.toInt(),h.toInt())
        if(left>u*.55f && deck.boxes.drop(1).none {it.overlaps(tag)}) {
            plaque(c,start,y-h/2,left,h,d)
            val width=if(left>1.9f*u)left*.54f else 0f
            if(width>0) {
                val stride=width/hearts
                val r=minOf(stride*.85f,h*.55f)
                for(i in 0 until hearts)heart(c,start+4*d+i*stride,y-r*.45f,r,i<life)
            }
            text(c,value,start+(left+width)*.5f,y,left-width-11*d,h*.55f,pearl)
        }
        plaque(c,a.x+2*d,a.y+2*d,a.w-4*d,a.h-4*d,d)
        if(phase<=0)return
        if(focus>=0){
            val skill=deck.boxes[8]
            val cx=skill.x+skill.w*.5f
            val cy=skill.y+skill.h*.5f
            val radius=minOf(skill.w,skill.h)*.474f
            paint.style=Paint.Style.STROKE
            paint.strokeWidth=2.3f*d
            paint.color=if(ready)0xff99ffe7.toInt() else 0xffb387f4.toInt()
            c.drawArc(cx-radius,cy-radius,cx+radius,cy+radius,-90f,focus*12f,false,paint)
            paint.style=Paint.Style.FILL
        }
        val x=if(a.y<u)start+left+4*d else 4*d
        val span=minOf(end-x-3*d,7.8f*u)
        val center=(deck.width*.5f).coerceAtLeast(x+span/2).coerceAtMost(end-span/2-2*d)
        if(span>=u*1.3f) {
            val l=center-span/2
            plaque(c,l,3*d,span,u,d)
            text(c,name,center,u*.30f,span*.88f,u*.34f,pearl)
            val seg=(span-14*d)/12
            val ratio=(hp.toFloat()/max.coerceAtLeast(1)).coerceIn(0f,1f)
            for(i in 0..11) {
                val s=l+7*d+i*seg
                val w=(seg-d).coerceAtLeast(1f)
                paint.color=0xff4b273f.toInt();c.drawRect(s,u*.52f,s+w,u*.77f,paint)
                val len=w*(ratio*12-i).coerceIn(0f,1f)
                paint.color=ruby;c.drawRect(s,u*.52f,s+len,u*.77f,paint)
                paint.color=0xffff8683.toInt();c.drawRect(s,u*.52f,s+len,u*.57f,paint)
            }
            text(c,count,center,u*.9f,span*.85f,u*.225f,pearl)
            if(span>4*u)for(side in intArrayOf(-1,1))for(i in 0..2){
                val leaf=l+span*.5f+side*(span*.45f-i*5*d)
                paint.color=if(i==1)gold else 0xff63cabc.toInt()
                c.drawOval(leaf-1.7f*d,6*d+i%2*4*d,leaf+1.7f*d,12*d+i%2*4*d,paint)
            }
        }
        val width=minOf(7*u,deck.width-10*d)
        val top=if(deck.upper)u*2+11*d else u+9*d
        val line=NightBox(((deck.width-width)/2).toInt(),top.toInt(),width.toInt(),(u*.68f).toInt())
        if(deck.boxes.none { it.overlaps(line) }){
            plaque(c,line.x.toFloat(),top,width,u*.65f,d)
            text(c,cue,deck.width*.5f,top+u*.295f,width-16*d,u*.34f,gold)
            if(phase==1 && windup>0){
                val edge=line.x+9*d
                val bar=width-18*d
                paint.color=0xff54405d.toInt()
                c.drawRect(edge,top+.537f*u,edge+bar,top+.578f*u,paint)
                paint.color=if(windup<=8)ruby else if(ready)0xff83ebcc.toInt() else gold
                c.drawRect(edge,top+.537f*u,edge+bar*windup/60f,top+.578f*u,paint)
            }
        }
    }
}
