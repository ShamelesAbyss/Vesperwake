// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import com.shamelessabyss.vesperwake.core.NightLayout
import com.shamelessabyss.vesperwake.core.DuelPlates
import com.shamelessabyss.vesperwake.core.duelPlates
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
    private var guardBeat=0
    private var ember:EmberWindow?=null
    private var shortCue=""
    private val crest=Path()
    private var previousDeck:NightLayout?=null
    private lateinit var bands:DuelPlates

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
        // The last eleven ticks are the perfect guard window. This ring
        // only cues timing. The authoritative impact still tests position.
        val beat=guardCue(next,w?.get(15) ?: 0,skill?.guardRest ?: -1)
        val opening=road?.ember?.takeIf { next==3 }
        val messageChanged=opening?.cue!=ember?.cue || opening?.bonus!=ember?.bonus
        val redraw=windup!=remaining || focus!=focusStep || beat!=guardBeat ||
            opening?.remaining!=ember?.remaining || opening?.span!=ember?.span
        ember=opening
        guardBeat=beat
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
        if(!messageChanged && ready==canCast && ability==kind && contact==feedback && phase==next && bossId==id && hp==current && max==total && effect==attack &&
            life==lit && hearts==slots && value.startsWith(label) && value.endsWith(" $n"))return redraw
        ready=canCast;ability=kind
        if(id!=bossId)huntCrest(crest,id)
        bossId=id;phase=next;hp=current;max=total;effect=attack
        life=lit;hearts=slots;value=label+n
        name=if(w!=null)road.boss() else ""
        contact=feedback
        count=when {
            damage>0 && flags and 32!=0 -> "$hp / $max   Crit -$damage"
            damage>0 -> "$hp / $max   -$damage"
            else -> "$hp / $max"
        }
        val reversal=if(kind in 7..11 && canCast)skill?.skillName else null
        shortCue=opening?.instruction().orEmpty()
        cue=if(opening!=null)opening.name+"   |   "+shortCue else HuntPlate.cue(next,flags,reversal) ?: when(next) {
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
        if(deck!==previousDeck){
            bands=deck.duelPlates()
            previousDeck=deck
        }
        val start=(a.x+a.w).toFloat()
        val y=a.y+.5f*a.h
        val h=.67f*a.h
        val left=if(phase>0)bands.life?.w?.toFloat() ?: 0f else {
            val end=deck.boxes.drop(1).filter {it.x>=start && it.y<y+h/2 && it.y+it.h>y-h/2}
                .minOfOrNull {it.x} ?: deck.width
            minOf(end-start-6*d,3.65f*u)
        }
        if(left>u*.55f && (phase>0 || deck.boxes.drop(1).none {
                it.overlaps(NightBox(start.toInt(),(y-h/2).toInt(),left.toInt(),h.toInt()))
            })) {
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
        if(guardBeat>0){
            val guard=deck.boxes[7]
            val gx=guard.x+guard.w*.5f
            val gy=guard.y+guard.h*.5f
            val r=minOf(guard.w,guard.h)*.46f
            paint.style=Paint.Style.STROKE
            paint.strokeWidth=if(guardBeat<=11)4f*d else 2f*d
            paint.color=if(guardBeat<=11)0xff88ffe1.toInt() else gold
            c.drawArc(gx-r,gy-r,gx+r,gy+r,-90f,if(guardBeat<=11)360f else (25-guardBeat)*25f,false,paint)
            paint.style=Paint.Style.FILL
        }
        bands.boss?.let { plate ->
            val height=plate.h.toFloat()
            val span=plate.w.toFloat()
            val center=plate.x+span/2
            val l=plate.x.toFloat()
            val saved=c.save()
            c.translate(0f,plate.y-3*d)
            plaque(c,l,3*d,span,height,d)
            val decorate=span>=height*4 && !crest.isEmpty
            text(c,name,center,height*.30f,if(decorate)span-height*1.28f else span*.88f,height*.34f,pearl)
            if(decorate) {
                val pixel=height*.047f
                paint.color=ember?.cue?.ink ?: 0xff78d7cb.toInt()
                for(side in -1..1 step 2){
                    val mark=c.save()
                    c.translate(center+side*(span*.5f-height*.36f),height*.30f)
                    c.scale(-side*pixel,pixel)
                    c.drawPath(crest,paint)
                    paint.color=gold
                    c.drawRect(-.5f,-.5f,.5f,.5f,paint)
                    c.restoreToCount(mark)
                    paint.color=ember?.cue?.ink ?: 0xff78d7cb.toInt()
                }
            }
            val seg=(span-14*d)/12
            val ratio=(hp.toFloat()/max.coerceAtLeast(1)).coerceIn(0f,1f)
            for(i in 0..11) {
                val s=l+7*d+i*seg
                val w=(seg-d).coerceAtLeast(1f)
                paint.color=0xff4b273f.toInt();c.drawRect(s,height*.52f,s+w,height*.77f,paint)
                val len=w*(ratio*12-i).coerceIn(0f,1f)
                paint.color=ruby;c.drawRect(s,height*.52f,s+len,height*.77f,paint)
                paint.color=0xffff8683.toInt();c.drawRect(s,height*.52f,s+len,height*.57f,paint)
            }
            text(c,count,center,height*.9f,span*.85f,height*.225f,pearl)
            c.restoreToCount(saved)
        }
        bands.cue?.let { line ->
            val height=line.h*1.5f
            val top=line.y.toFloat()
            val width=line.w.toFloat()
            plaque(c,line.x.toFloat(),top,width,height*.65f,d)
            val window=ember
            val label=when {
                guardBeat in 1..11 -> "Parry now"
                window!=null && width<8*line.h -> shortCue
                else -> cue
            }
            val ink=window?.cue?.ink ?: if(guardBeat in 1..11)0xff88ffe1.toInt() else gold
            text(c,label,line.x+width*.5f,top+height*.295f,width-16*d,height*.34f,ink)
            if(window!=null || phase==1 && windup>0){
                val edge=line.x+9*d
                val bar=width-18*d
                paint.color=0xff54405d.toInt()
                c.drawRect(edge,top+.537f*height,edge+bar,top+.578f*height,paint)
                paint.color=window?.cue?.ink ?: if(windup<=8)ruby else if(ready)0xff83ebcc.toInt() else gold
                val ratio=window?.progress ?: (windup/60f)
                c.drawRect(edge,top+.537f*height,edge+bar*ratio,top+.578f*height,paint)
                if(window?.stage==2) {
                    paint.color=pearl
                    for(i in 1..2) {
                        val tick=edge+bar*i/3f
                        c.drawRect(tick-d,top+.495f*height,tick+d,top+.60f*height,paint)
                    }
                }
            }
        }
    }
}

// Seven-pixel silhouettes cut into each end of the nameplate. Rebuild
// one path when the encounter changes, independent of HUD scale or frame.
private val crests=arrayOf(
    intArrayOf(0x08,0x49,0x6b,0x2a,0x1c,0x08,0x08), // reeds
    intArrayOf(0x08,0x1c,0x22,0x22,0x22,0x7f,0x08), // bell
    intArrayOf(0x2a,0x55,0x41,0x55,0x63,0x3e,0x1c), // pearl
    intArrayOf(0x0e,0x1c,0x38,0x7f,0x0e,0x1c,0x30), // bolt
    intArrayOf(0x0a,0x54,0x00,0x3e,0x63,0x55,0x7f), // furnace
    intArrayOf(0x1c,0x14,0x3e,0x08,0x49,0x6b,0x3e), // anchor
    intArrayOf(0x08,0x49,0x6b,0x6b,0x49,0x08,0x08), // choir
    intArrayOf(0x1c,0x22,0x55,0x41,0x55,0x22,0x1c), // honeycomb
    intArrayOf(0x08,0x1c,0x36,0x7f,0x36,0x1c,0x08), // star
    intArrayOf(0x08,0x0c,0x26,0x73,0x63,0x55,0x36)  // flame
)
private fun huntCrest(path:Path,id:Int) {
    path.rewind()
    val rows=crests.getOrNull(id-1) ?: return
    for(row in 0..6)for(col in 0..6)if(rows[row] and (64 ushr col)!=0){
        path.addRect(col-3.5f,row-3.5f,col-2.5f,row-2.5f,Path.Direction.CW)
    }
}
