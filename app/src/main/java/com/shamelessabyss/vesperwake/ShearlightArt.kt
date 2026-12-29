// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.cos
import kotlin.math.sin

/** One cut, one mote. A relayed moth leaves the crown at the phase
 * of the last native flight and banks back out over the new shoot. */
internal object ShearlightArt {
    fun draw(b:LumenQuadBatch,cut:Shearlight,pose:TrailPose,tick:Long,
        sx:Float,sy:Float,u:Float,px:Double,py:Double) {
        if(!pose.shear || cut.pose(tick)!=pose || !b.canFitScene(if(cut.relay || cut.windfall)17 else 7))return
        val age=(tick-cut.start).toInt()
        val s=u/32f
        val face=if(cut.left)-1 else 1
        val root=sx+(cut.x+.5-px).toFloat()*u
        val floor=sy+(cut.y-py).toFloat()*u
        val glove=sx+face*(11.5f+pose.handX)*s
        val knuckle=sy+(.5f+pose.handY)*s
        if(cut.windfall) {
            cutting(b,age,root,floor,cut.side,glove,knuckle,s)
            return
        }
        val color=when(cut.zone){1->0xff68fffd.toInt();2->0xffffd470.toInt();else->0xffcb91ff.toInt()}
        val t=(age/9f).coerceAtMost(1f)
        val cage=((age-22)/3f).coerceIn(0f,1f)
        val x=(root+cut.side*.7f*u)*(1f-t)+glove*(t-cage)+cage*(sx+face*(pose.lampX-13)*s)
        val y=(floor-cut.shelf*u)*(1f-t)+knuckle*(t-cage)+cage*(sy+(pose.lampY-19)*s)-t*(1-t)*.85f*u
        val weight=if(age<26)1f else (32-age)/6f
        val flash=s*weight
        val mist=color and 0xffffff or 0x3c000000
        b.rect(x-5*flash,y-3*flash,x+5*flash,y+3*flash,mist)
        b.rect(x-3*flash,y-5*flash,x+3*flash,y+5*flash,mist)
        b.rect(x-2*flash,y-flash,x+2*flash,y+flash,color)
        b.rect(x-flash,y-2*flash,x+flash,y+2*flash,color)
        b.rect(x-flash,y-flash,x+flash,y+flash,-1)
        val phase=(age%8)*.7853982f
        val dx=cos(phase)*6*flash
        val dy=sin(phase)*4*flash
        b.rect(x+dx-flash,y+dy-flash,x+dx+flash,y+dy+flash,color)
        b.rect(x-dx-flash,y-dy-flash,x-dx+flash,y-dy+flash,color)
        if(!cut.relay)return

        val a=(cut.start%240L)*.02617994f
        val fly=age/31f
        val span=(1.5f-.83f*sin(a))*(1f-fly)+.45f*fly
        val height=1.50f+.083f*sin(2*a)+.025f*sin(7*a)
        val wx=root+cut.side*span*u
        val wy=floor-u*(height*(1f-fly)+fly*.66f+fly*(1f-fly)*3.8f)
        val wing=s*(.35f+.65f*(.5f+.5f*cos(a*15+age*.88f)))*(1f-.65f*fly)
        val silk=when(cut.zone){1->0xffee91d6.toInt();2->0xff69faff.toInt();else->0xffff96da.toInt()}
        var d=-1
        while(d<=1) {
            val tip=wx+d*wing*5
            b.rect(tip-3*wing,wy-4*wing,tip+3*wing,wy+wing,silk)
            b.rect(tip-2*wing,wy-6*wing,tip+2*wing,wy-3*wing,color)
            b.rect(tip-wing,wy-5*wing,tip+wing,wy-3*wing,-1)
            b.rect(wx+d*3*wing-wing,wy,wx+d*3*wing+wing,wy+3*wing,color)
            d+=2
        }
        b.rect(wx-s,wy-2*s,wx+s,wy+2*s,0xff352354.toInt())
        b.rect(wx-s,wy-2*s,wx+s,wy,0xfffff4bc.toInt())
    }

    // A copper kernel lifts from the new shoot. The two moss leaves
    // unfurl on opposite sides and fold against the seed in the palm.
    // Five quads per leaf and seven for the seed, within the moth budget.
    private fun cutting(b:LumenQuadBatch,age:Int,root:Float,floor:Float,lean:Int,
        hand:Float,palm:Float,s:Float) {
        val t=(age/12f).coerceAtMost(1f)
        val drift=4*t*(1-t)
        val x=hand*t+(root+lean*5*s)*(1-t)+lean*drift*7*s
        val y=palm*t+(floor-52*s)*(1-t)-drift*12*s
        val size=s*(1f-((age-23)/9f).coerceIn(0f,1f))
        val fold=((age-13)/11f).coerceIn(0f,1f)
        val span=(6+drift*5-4*fold)*size
        var d=-1
        while(d<=1) {
            val tip=x+d*span
            val flutter=sin(age*.48f+d*lean*1.2f)
            val top=y-(5+drift*2+flutter*2)*size
            val w=size*(1f+.2f*flutter)
            val shadow=0xff143335.toInt()
            val green=if(d==lean)0xff56bc85.toInt() else 0xff86d45a.toInt()
            b.rect(tip-3*w,top-2*size,tip+3*w,top+3*size,shadow)
            val base=tip-d*2*w
            b.rect(base-2*w,top+size,base+2*w,top+5*size,shadow)
            b.rect(tip-2*w,top-size,tip+2*w,top+2*size,green)
            b.rect(base-w,top+size,base+w,top+4*size,green)
            b.rect(tip-w,top-size,tip+w,top+size,0xffecff9b.toInt())
            d+=2
        }
        val rim=0xff492338.toInt()
        b.rect(x-3*size,y-3*size,x+3*size,y+3*size,rim)
        b.rect(x-2*size,y-4*size,x+2*size,y+4*size,rim)
        b.rect(x-size,y+3*size,x+size,y+5*size,rim)
        b.rect(x-2*size,y-2*size,x+2*size,y+2*size,0xffcd6637.toInt())
        b.rect(x-size,y+size,x+size,y+3*size,0xffec9137.toInt())
        b.rect(x-2*size,y-2*size,x+size,y+size,0xffffc755.toInt())
        b.rect(x-size,y-3*size,x+size,y-size,0xfffff1b2.toInt())
    }
}
