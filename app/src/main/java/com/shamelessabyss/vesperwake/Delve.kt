// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.sin

/** RRT1 Dig. Direction and yield come directly from the exposed face in Rust. */
internal object Delve {
    fun title(n:Int):String {
        val bed=when(abs(n)) { 2->"Shale"; 3->"Limestone"; else->"Basalt" }
        return "$bed glass   /   "+if(n<0)"West wall" else "East wall"
    }

    fun recipe(n:Int,reason:Int)=when(reason) {
        1->"Bring 1 moss to fire the wall"
        2->"Make room for stone and Lumen"
        3->"No room for another cut"
        else->"1 moss + wall   /   +"+abs(n)+" Lumen"
    }

    // Keep the fractured rim and three facets on the single visible stone
    // cell. Unavailable recipes remain visible without the bright glint.
    fun draw(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,
             px:Double,py:Double,tick:Long,n:Int,ready:Boolean) {
        if(abs(n) !in 2..4 || !b.canFitScene(26))return
        val s=u/16f
        val left=mx+(floor(px)+(if(n<0)-1 else 1)-cx).toFloat()*u
        val top=my+(round(py+.72)-1-cy).toFloat()*u
        val ink=0xff231c3a.toInt()
        val edge=when(abs(n)){
            2->0xff5dd9cf.toInt()
            3->0xffbe98ff.toInt()
            else->0xffff855a.toInt()
        }
        val pulse=sin((tick%120)*.05235988f)
        val core=if(ready)0xfffff2bc.toInt() else 0xff79728a.toInt()
        fun block(x:Int,y:Int,w:Int,h:Int,color:Int){
            val l=left+(if(n>0)x else 16-x-w)*s
            b.rect(l,top+y*s,l+w*s,top+(y+h)*s,color)
        }
        block(0,4,8,9,ink)
        block(3,2,8,12,ink)
        block(9,5,4,6,ink)
        block(1,6,9,5,0xff493a68.toInt())
        for(i in 0..2) {
            val x=2+i*3
            val y=if(i==1)3 else 6-i
            block(x,y+1,3,11-y,edge)
            block(x+1,y,1,12-y,edge)
            block(x+1,y+1,1,3,core)
            block(x,y+4,1,2,ink)
        }
        block(2,12,4,1,edge)
        block(6,13,2,1,edge)
        if(ready && pulse>.1f) {
            val p=if(pulse>.7f)2 else 1
            block(6-p,4,1+2*p,1,core)
            block(6,4-p,1,1+2*p,core)
        }
    }
}
