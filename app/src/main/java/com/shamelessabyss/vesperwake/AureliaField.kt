// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.MobileIntent
import kotlin.math.*

/** A read-only overlay on the current native pose. No simulated hits or anchors. */
internal fun aureliaField(b:LumenQuadBatch,road:WaterRoad,input:MobileIntent,x:Float,y:Float,
    u:Float,playerX:Double,playerY:Double,tick:Long,attacking:Boolean,chainDrawn:Boolean=false) {
    val s=road.scenery ?: return
    if(!b.canFitScene(172))return
    val gold=0xffffcd77.toInt()
    val pearl=0xfffff4d7.toInt()
    val green=0xff93f9dd.toInt()
    val violet=0xffd993ff.toInt()
    fun dot(px:Float,py:Float,r:Float,color:Int,extra:Int=0)=b.rect(px-r,py-r,px+r,py+r,color,extra)
    if(road.duel && s.focusWord!=0){
        val focus=(s.focusWord and 255).coerceAtMost(120)/120f
        val left=x-.8f*u
        val top=y-1.37f*u
        b.rect(left,top,x+.8f*u,top+.12f*u,0xcf221431.toInt())
        if(focus>0f)b.rect(left,top,left+focus*1.6f*u,top+.08f*u,if(s.skillReady)green else violet)
    }
    if(road.duel && s.castWord!=0){
        val kind=s.castWord and 15
        val age=(s.castWord ushr 4) and 255
        val burst=(s.castWord ushr 12) and 15
        val px=x+(s.castX/64.0-playerX).toFloat()*u
        val py=y+(s.castY/64.0-playerY).toFloat()*u
        val hue=when(kind){
            3->0xffff8143.toInt()
            4->0xff79e5ff.toInt()
            5->gold
            6->violet
            7->green
            8->pearl
            9->gold
            10->0xff75bcff.toInt()
            11->0xffff815d.toInt()
            else->green
        }
        if(burst>0){
            val radius=when(kind){6->1.4f;5->.9f;9->1.05f;11->.45f;else->.58f}*(1f-burst/13f)*u
            for(i in 0 until 20){
                val a=i*.3141593f
                val reach=when(kind) {
                    7->radius*(1f+.44f*sin(5f*a))
                    9->radius*(if(i%2==0)1.28f else .6f)
                    11->radius*(if(i%5==0)2.6f else 1.4f)
                    else->radius
                }
                val height=if(kind==10).56f else 1f
                dot(px+cos(a)*reach,py+sin(a)*reach*height,u*.068f,if(i%3==0)pearl else hue)
            }
        }else if(kind<=2){
            val returning=Recurve.age(s) in 33..47
            if(returning && b.canFitScene(20)) {
                val vx=(s.castWord shl 8 shr 24)/128f
                val vy=(s.castWord shr 24)/128f
                for(i in 4 downTo 1)dot(px-vx*u*.48f*i,py-vy*u*.48f*i,
                    (.125f-.018f*i)*u,if(i==1)pearl else 0xb374f9d7.toInt())
            }
            val a=age*.46f*if(s.castWord shl 8 shr 24<0)-1 else 1
            for(i in -3..3)dot(px+cos(a)*u*.11f*i,py+sin(a)*u*.11f*i,u*.07f,if(i>0)pearl else gold)
            if(kind==1)for(j in -2..2){
                dot(px+(.28f*cos(a)-j*.08f*sin(a))*u,py+(.28f*sin(a)+j*.08f*cos(a))*u,u*.09f,hue)
            }
        }else{
            val dx=(s.castWord shl 8 shr 24)/128f
            val dy=(s.castWord shr 24)/128f
            for(i in 1..6)dot(px-dx*u*.52f*i,py-dy*u*.52f*i,u*(.108f-i*.013f),hue)
            dot(px,py,.23f*u,hue);dot(px,py,.125f*u,pearl)
            for(i in 0..5){
                val a=age*.24f+i*1.0472f
                dot(px+cos(a)*u*.35f,py+sin(a)*u*.35f,u*.055f,hue)
            }
        }
    }
    if(s.hooked){
        val dx=(s.hookX+.5-playerX).toFloat()*u
        val dy=(s.hookY+.5-playerY).toFloat()*u
        if(!chainDrawn && !Mooring.draw(b,s.cord,s.hookX,s.hookY,x,y,dx,dy,u)){
            val segments=(hypot(dx,dy)*5/u).roundToInt().coerceIn(1,64)
            for(i in 1..segments){
                val t=i.toFloat()/segments
                dot(x+dx*t,y+dy*t,u*.095f,if(i%3==0)pearl else gold)
            }
        }
        b.strokeRect(x+dx-.2f*u,y+dy-.2f*u,x+dx+.2f*u,y+dy+.2f*u,u*.08f,green)
    } else if(s.riding) {
        val q=u/16
        val direction=if(input.moveAxis<0)-1 else 1
        val stride=if(abs(input.moveAxis)<.08)0 else if(tick%18<9)2 else -2
        fun part(l:Int,t:Int,w:Int,h:Int,color:Int) {
            val a=x+q*(if(direction==1)l else -l-w)
            b.rect(a,y+t*q,a+w*q,y+(t+h)*q,color)
        }
        val hide=0xff448589.toInt()
        val dark=0xff264356.toInt()
        for(i in -1..1 step 2){
            part(i*6-1,7,2,3,dark)
            part(i*(6+stride)-1,9,2,3,green)
        }
        part(-12,2,5,2,green);part(-14,3,3,3,hide)
        part(-9,3,18,6,dark);part(-9,2,17,5,hide)
        part(-4,1,8,4,0xff8a4550.toInt());part(-4,4,8,1,gold)
        part(6,-3,5,9,hide);part(8,-5,6,5,green);part(12,-3,4,3,hide)
        part(11,-4,1,1,pearl)
        for(i in 0..4)part(8-i,-6-i,2,2,gold)
        part(7,-12,1,6,pearl);part(3,-12,1,4,green);part(10,-9,1,5,gold)
    }
    if(s.ward>0)for(i in 0..23) {
        val angle=(i+tick%90/90f)*PI/12
        dot(x+cos(angle).toFloat()*u*.8f,y+sin(angle).toFloat()*u,u*.045f,if(i%4==0)pearl else violet)
    }
    if(s.guarding>0)for(i in 0..19){
        val angle=i*PI/10
        dot(x+cos(angle).toFloat()*u*.65f,y+sin(angle).toFloat()*u*.85f,u*.087f,if(s.guarding>12)green else gold)
    }
    if(!attacking || !input.aimActive)return
    val ax=input.aimX.toFloat()
    val ay=input.aimY.toFloat()
    if(!road.duel)return
    // Brief contact pose on a confirmed hit. Walking, parrying and reticle
    // updates continue on the live clock, even during the hold.
    val flash=road.wild?.get(5)?.let { it ushr 6 and 31 } ?: 0
    val phase=if(flash in 22..24).56f else (tick%18)/18f
    val angle=atan2(ay,ax)
    val kit=s.worn
    val bow=kit.hasKit(2) || kit.hasKit(23) || kit.hasKit(26)
    val thrust=kit.hasKit(1) || bow || kit.hasKit(28)
    val width=when {
        kit.hasKit(16)->2.1f
        kit.hasKit(13) || kit.hasKit(27)->1.8f
        kit.hasKit(15)->1.6f
        kit.hasKit(14)->1.28f
        else->1.05f
    }
    val trails=if(kit.hasKit(14))2 else 1
    for(j in 0 until trails)for(i in 0..14){
        val fraction=i/14f
        val sweep=(phase*2f-1f-fraction*.72f).coerceIn(-1f,1f)
        val turn=angle+if(thrust)0f else sweep*width*.5f*(if(j==0)1 else -1)
        val r=u*if(thrust).45f+fraction*(.8f+sin(phase*PI).toFloat()*.85f)
            else (if(kit.hasKit(15))1.7f else 1.18f)-fraction*.34f
        val hue=when {
            kit.hasKit(28)->violet
            kit.hasKit(27)->green
            i<4->pearl
            else->gold
        }
        dot(x+cos(turn)*r,y+sin(turn)*r,u*if(kit.hasKit(16)).09f else .055f,hue,LumenQuadBatch.FX_WEAPON_TRAIL or LumenQuadBatch.FX_EMISSIVE_GLOW)
    }
}
