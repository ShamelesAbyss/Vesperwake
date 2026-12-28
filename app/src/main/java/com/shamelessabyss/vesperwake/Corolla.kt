// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.*

/** Pass the newest friendly spell behind the actual Hero pixels when it
 * blooms close to the hand. Enemy bolts stay in the danger layer. Only
 * the RRT1 step controls position and progress, including still frames. */
internal object Corolla {
    private val gold=0xffffcd77.toInt()
    private val pearl=0xfffff4d7.toInt()
    private val green=0xff93f9dd.toInt()
    private val violet=0xffd993ff.toInt()
    private val calyx=0xff338da1.toInt()

    fun behind(b:LumenQuadBatch,s:RootsPanel?,x:Float,y:Float,u:Float,
               playerX:Double,playerY:Double):Boolean {
        if(s==null || s.castWord==0 || s.castWord and 15 !in 1..11 ||
            abs(s.castX/64.0-playerX)>2.25 || abs(s.castY/64.0-playerY)>2.5 ||
            !b.canFitScene(LumenQuadBatch.OUTFIT_RESERVE))return false
        cast(b,s,x,y,u,playerX,playerY)
        return true
    }

    // All shapes fit the previous twenty-cut maximum. The late pass
    // can still paint the full effect when the early budget is tight.
    fun cast(b:LumenQuadBatch,s:RootsPanel,x:Float,y:Float,u:Float,playerX:Double,playerY:Double) {
        if(s.castWord==0 || !b.canFitScene(20))return
        fun dot(px:Float,py:Float,r:Float,color:Int)=b.rect(px-r,py-r,px+r,py+r,color)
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
            if(kind==7) {
                briar(b,px,py,u,burst)
                return
            }
            val radius=when(kind){6->1.4f;5->.9f;9->1.05f;11->.45f;else->.58f}*(1f-burst/13f)*u
            for(i in 0 until 20){
                val a=i*.3141593f
                val reach=when(kind) {
                    9->radius*(if(i%2==0)1.28f else .6f)
                    11->radius*(if(i%5==0)2.6f else 1.4f)
                    else->radius
                }
                val height=if(kind==10).56f else 1f
                dot(px+cos(a)*reach,py+sin(a)*reach*height,u*.068f,if(i%3==0)pearl else hue)
            }
        }else if(kind<=2){
            val returning=Recurve.age(s) in 33..47
            if(returning) {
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

    // Each curled green shoot leaves a blue cup behind as its tip
    // turns outward. Five spokes, each with a stepped stem and a pearl.
    fun briar(b:LumenQuadBatch,x:Float,y:Float,u:Float,burst:Int) {
        if(burst !in 1..12 || u !in 1f..2048f || !b.canFitScene(20))return
        val t=(12-burst)/11f
        val reach=(.48f+.65f*t)*u
        val curl=(.106f-.08f*t)*u
        val stalk=(.17f+.15f*sin(t*PI.toFloat()))*u
        fun bead(px:Float,py:Float,r:Float,c:Int)=b.rect(px-r,py-r,px+r,py+r,c)
        for(i in 0..4) {
            val angle=-1.92f+i*1.2566371f+t*.70f
            val dx=cos(angle)
            val dy=sin(angle)
            val px=x+dx*reach
            val py=y+dy*reach
            bead(px-dx*stalk+dy*curl,py-dy*stalk-dx*curl,.063f*u,green)
            bead(px,py,.11f*u,calyx)
            bead(px,py,.07f*u,green)
            bead(px+dx*.116f*u,py+dy*.116f*u,.04f*u,pearl)
        }
    }
}
