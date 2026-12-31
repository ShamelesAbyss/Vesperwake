// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.min

/** The field still owns one heading, four action slots and four or six tabs.
 * Draw on that exact grid. Blank action positions expose the continuous inlay.
 * Atlas rectangles match eidolith_field_marks.hpp. Nothing here grants a verb. */
internal object FieldStrip {
    private const val HUD = LumenQuadBatch.FLAG_CRITICAL
    private const val PAPER = 0xfff8ebdd.toInt()
    private const val HONEY = 0xffffd691.toInt()
    private const val MINT = 0xffa4f4df.toInt()
    private const val LILAC = 0xffd8cdea.toInt()
    private const val ALERT = 0xffff987a.toInt()

    private fun emblem(page:Int) = when(page) {
        8 -> 7
        in 0..6 -> page
        else -> 0
    }

    internal fun actionMark(panel:RootsPanel,verb:Int) = when(verb) {
        120 -> 8
        121 -> 9
        122 -> 10
        123,124,127,130 -> 11
        125,132,133,134,135,163,166,167 -> 12
        126,Sporelight.TEND,203 -> 13
        128,129,147,148,150,151,198,199,209,216,217,222,223 -> 14
        131,204 -> 15
        144,145,149,194,205,206 -> 2
        146,152 -> 16
        153 -> 32
        154,155,156,164,176,197,208 -> 17
        160,168,221 -> 19
        161 -> 5
        162 -> 20
        165,200 -> 33
        169 -> 21
        170,174,175 -> 22
        173 -> if(panel.p[8]==0)22 else 23
        171,220 -> 23
        172,225 -> 35
        190,191,192,195,196,207 -> 24
        193,227,228 -> 30
        201 -> 34
        202 -> 25
        210 -> 27
        211 -> 28
        212 -> when(panel.p[15]) { in 3..5 -> 31; in 17..19 -> 30; else -> 26 }
        213 -> when(panel.p[15]) {
            in 1..2,in 13..16,23 -> 18
            in 3..5 -> 31
            21 -> 32
            else -> 29
        }
        214 -> 7
        215,218 -> 6
        219 -> 0
        224 -> 11
        226,229 -> 31
        else -> emblem(panel.page)
    }

    private fun badge(b:LumenQuadBatch,id:Int,x:Float,y:Float,side:Float,tint:Int=-1) {
        val u=(2+id%12*20)/256f
        val v=(114+id/12*20)/256f
        b.textured(x,y,x+side,y+side,u,v,u+16/256f,v+16/256f,tint,LumenQuadBatch.TEX_UI or HUD)
    }

    private fun inlay(b:LumenQuadBatch,id:Int,x:Float,y:Float,w:Float,h:Float) {
        val u=(2+id%2*128)/256f
        val v=(177+id/2*20)/256f
        b.textured(x,y,x+w,y+h,u,v,u+124/256f,v+18/256f,-1,LumenQuadBatch.TEX_UI or HUD)
    }

    private fun centered(b:LumenQuadBatch,font:LumenUiAtlas,label:String,
                         x:Float,cy:Float,w:Float,size:Float,tone:Int) {
        val em=min(size,w/font.measureWidth(label,1f).coerceAtLeast(1f))
        b.text(font,label,x+(w-font.measureWidth(label,em))/2f,cy-em*.5f,em,tone,HUD)
    }

    // Remove visual padding intended for a centered string. The original
    // description, quote and action labels remain available to TalkBack.
    private fun heading(b:LumenQuadBatch,font:LumenUiAtlas,line:String,
                        x:Float,cy:Float,w:Float,size:Float,tone:Int) {
        val text=line.replace("   /   "," / ").replace("  /  "," / ").replace("   ","  ")
        val em=min(size,w/font.measureWidth(text,1f).coerceAtLeast(1f))
        b.text(font,text,x,cy-em*.5f,em,tone,HUD)
    }

    /** Only the idle expedition card. The title remains gold when the
     * whole card is a tap target. Keep long locations ahead of the crest. */
    fun trail(b:LumenQuadBatch,font:LumenUiAtlas,x:Float,y:Float,w:Float,h:Float,
              title:String,detail:String,mark:Int,active:Boolean) {
        val d=h/48f
        val edge=if(active) FieldCaption.GOLD else 0xffc2a1de.toInt()
        FieldCaption.frame(b,x,y,x+w,y+h,d,edge)
        val titleInk=if(active) FieldCaption.GOLD else FieldCaption.PEARL
        val sub=detail.replace("   /   "," / ").replace("  /  "," / ")
        val required=maxOf(min(w*.93f,font.measureWidth(title,h*.36f)),
                           min(w*.90f,font.measureWidth(detail,h*.30f))*sub.length/detail.length.coerceAtLeast(1))
        val side=minOf(30*d,w-required-22*d)
        if(side<18*d) {
            centered(b,font,title,x+w*.035f,y+h*.28f,w*.93f,h*.36f,titleInk)
            centered(b,font,sub,x+w*.05f,y+h*.71f,w*.90f,h*.30f,MINT)
            return
        }
        badge(b,mark,x+7*d,y+(h-side)*.5f,side)
        val seam=x+side+11*d
        b.gradient(seam,y+7*d,seam+d,y+h-7*d,edge,0xff745175.toInt(),HUD)
        val left=x+side+16*d
        val room=w-side-22*d
        heading(b,font,title,left,y+h*.28f,room,h*.36f,titleInk)
        heading(b,font,sub,left,y+h*.71f,room,h*.30f,MINT)
    }

    // Reuse the UI atlas, including the foldable belt's tool vocabulary.
    private fun offerMark(verb:Int)=when(verb) {
        80,84 -> 2 // pick
        81,82,83,92,99 -> 32 // lift
        85 -> 18
        89,in 100..110,in 115..119 -> 30
        91 -> 19
        93 -> 26
        94 -> 17
        95 -> 0
        96 -> 29
        97,98 -> 35
        in 111..114 -> 13
        else -> -1
    }

    /** Slot boundaries belong to WaterRoad. Use an illustrated key only
     * when the complete command fits at the largest actionLabel size.
     * In particular, a cost and its material always stay together here. */
    fun offer(b:LumenQuadBatch,font:LumenUiAtlas,l:Float,y:Float,w:Float,h:Float,
              verb:Int,label:String) {
        val d=h/48f
        val cy=y+h*.5f
        val mark=offerMark(verb)
        val cost=verb==97 || verb==98
        val edge=if(cost) FieldCaption.GOLD else 0xffaf90cc.toInt()
        FieldCaption.frame(b,l+2*d,y+2*d,l+w-2*d,y+h-2*d,d,edge)
        val em=h*.30f
        val step=font.measureWidth("M",em)
        var split=0
        var longest=label.length
        if(cost || step*longest>w-36*d) {
            for(i in 1 until label.lastIndex) if(label[i]==' ') {
                val n=maxOf(i,label.lastIndex-i)
                if(n<longest) { split=i; longest=n }
                if(cost)break
            }
        }
        val side=minOf(22*d,w-12*d-step*longest)
        if(mark<0 || side<15*d) {
            b.actionLabel(font,label,l+w*.5f,cy,w-8,h,FieldCaption.JADE,HUD)
            return
        }
        val start=l+(w-side-4*d-step*longest)*.5f
        badge(b,mark,start,cy-side*.5f,side)
        val cx=start+side+4*d+step*longest*.5f
        if(split==0) b.text(font,label,cx-step*longest*.5f,cy-em*.5f,em,PAPER,HUD)
        else {
            b.textRun(font,label,0,split,cx-step*split*.5f,cy-em*1.08f,em,PAPER,HUD)
            b.textRun(font,label,split+1,label.length,cx-step*(label.lastIndex-split)*.5f,
                cy+em*.08f,em,if(cost) HONEY else MINT,HUD)
        }
    }

    fun draw(panel:RootsPanel,b:LumenQuadBatch,font:LumenUiAtlas,x:Float,y:Float,w:Float,h:Float) {
        if(w<=0f || h<=0f)return
        val unit=h/48f
        val stroke=unit.coerceAtLeast(1f)
        val page=panel.page
        val danger=panel.dead || page==2 && (panel.p[14]!=0 || panel.p[17] in 3..4)
        val accent=if(danger) ALERT else MINT
        val bottom=y+3*h
        val tabY=y+2*h
        val right=x+w
        if(panel.open) {
            // Heading and scene form a single piece even at a bank where
            // no action is currently offered.
            b.gradient(x,y,right,y+h,0xee302344.toInt(),0xf2211b37.toInt(),HUD)
            b.rect(x,y,right,y+stroke,if(danger) ALERT else 0xff846f9e.toInt(),HUD)
            b.rect(x,y+stroke,x+2*unit,y+h,accent,HUD)
            val emblem=emblem(page)
            val fishing=page==3 && panel.p[27] and (256 or 512 or 1024)!=0
            val sign=when {
                panel.dead -> 19
                fishing -> if(panel.p[27] and 1024!=0) 22 else 21
                page==1 && panel.p[9]==0 -> 11
                else -> emblem
            }
            badge(b,sign,x+7*unit,y+10*unit,28*unit)
            val left=x+41*unit
            val width=(right-left-5*unit).coerceAtLeast(1f)
            heading(b,font,panel.title,left,y+15*unit,width,14.5f*unit,if(danger) ALERT else PAPER)
            heading(b,font,panel.detail,left,y+33*unit,width,11.5f*unit,accent)
            val scene=when {
                page==3 && !fishing -> if(panel.p[27] and 1!=0) 7 else 0
                page==6 && panel.p[17]==2 -> 0 // follow the bearing home
                else -> emblem
            }
            if((6..9).all { panel.verb(it)!=0 }) {
                b.rect(x,y+h,right,tabY,0xff201a35.toInt(),HUD)
            } else inlay(b,scene,x,y+h,w,h)
            val span=w/4f
            for(slot in 0..3) {
                val side=6+slot
                val verb=panel.verb(side)
                if(verb==0)continue
                val label=panel.label(side)
                if(label.isEmpty())continue
                val l=x+span*slot+2*unit
                val r=x+span*(slot+1)-2*unit
                val t=y+h+2*unit
                val base=tabY-2*unit
                val top=if(danger)0xff57323e.toInt() else 0xff254355.toInt()
                val shade=0xff201f37.toInt()
                // Chamfered key, bright edge and pressed-down shadow.
                b.gradient(l+2*unit,t,r-2*unit,base,top,shade,HUD)
                b.gradient(l,t+2*unit,l+2*unit,base-2*unit,top,shade,HUD)
                b.gradient(r-2*unit,t+2*unit,r,base-2*unit,top,shade,HUD)
                b.rect(l+2*unit,t,r-2*unit,t+stroke,accent,HUD)
                val widthText=(r-l-4*unit).coerceAtLeast(1f)
                val split=label.indexOf(' ')
                val long=split>0 && font.measureWidth(label,10*unit)>widthText
                val price=label.indexOf(" = ")
                if(long && price>split) {
                    centered(b,font,label.substring(0,split),l+2*unit,t+9*unit,widthText,11*unit,PAPER)
                    centered(b,font,label.substring(split+1,price),l+2*unit,t+22*unit,widthText,10*unit,HONEY)
                    centered(b,font,label.substring(price+1),l+2*unit,t+34*unit,widthText,9*unit,accent)
                } else {
                    val size=if(long) 16*unit else 21*unit
                    badge(b,actionMark(panel,verb),(l+r-size)/2,t+3*unit,size)
                    if(long) {
                        centered(b,font,label.substring(0,split),l+2*unit,t+24*unit,widthText,10*unit,PAPER)
                        centered(b,font,label.substring(split+1),l+2*unit,t+35*unit,widthText,10*unit,accent)
                    } else centered(b,font,label,l+2*unit,t+33*unit,widthText,11.5f*unit,PAPER)
                }
            }
        }
        // A single connected navigation rail. The active location is lit
        // only when its tab really is current. Dig and Market can instead
        // lead to Camp and Loft, which remain actionable destinations.
        val n=panel.tabCount
        val span=w/n
        b.gradient(x,tabY,right,bottom,0xef2c2141.toInt(),0xf218152e.toInt(),HUD)
        b.rect(x,tabY,right,tabY+stroke,0xff826691.toInt(),HUD)
        for(i in 0 until n) {
            val side=10+i
            val target=panel.navigation(side)
            val active=i==page && target==side
            val enabled=panel.enabled(target)
            val l=x+i*span
            val r=l+span
            if(active) {
                b.gradient(l,tabY,r,bottom,0xff533354.toInt(),0xff402640.toInt(),HUD)
                b.rect(l+2*unit,bottom-2*unit,r-2*unit,bottom,HONEY,HUD)
            } else if(i>0) {
                b.rect(l,tabY+7*unit,l+stroke,bottom-7*unit,0x654f456a.toInt(),HUD)
            }
            val tint=when { active -> HONEY; !enabled -> 0xffa599b5.toInt(); target!=side -> MINT; else -> LILAC }
            val art=emblem(target-10)
            val size=min(21*unit,span*.62f)
            badge(b,art,(l+r-size)/2,tabY+5*unit,size,
                if(active || enabled) -1 else 0x88bbb0cc.toInt())
            centered(b,font,panel.label(side),l+2*unit,tabY+35*unit,
                (span-4*unit).coerceAtLeast(1f),10.75f*unit,tint)
        }
    }
}
