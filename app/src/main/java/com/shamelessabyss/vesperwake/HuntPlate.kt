// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** WLD1 duel presentation only. Rust publishes both piercing and stagger
 * when LEVIATHAN breaks the guard. The open bit still gates the counter. */
internal object HuntPlate {
    private const val SPLIT=8 or 16
    private const val QUADS=16

    fun split(flags:Int)=flags and SPLIT==SPLIT

    fun cue(phase:Int,flags:Int,returnName:String?):String? {
        if(!split(flags))return null
        return when {
            phase==1 -> "Plate split   /   Block or dodge"
            phase==3 && flags and 1!=0 -> if(returnName==null) "Exposed core   |   Strike now"
                else "Return   |   "+returnName+" +40%"
            else -> null
        }
    }

    // Mirrored chipped shell halves. Leave the entire gold aim mark clear.
    // The halves separate only on a real opening, never on a host timer.
    fun draw(b:LumenQuadBatch,w:IntArray,x:Float,y:Float,u:Float,heroX:Double,heroY:Double,
             reserve:Int=0) {
        if(w.size!=28 || w[0]!=0x574c4431 || w[11] !in 1..10 || w[4]<=0 ||
            w[14] !in 1..3 || !split(w[5]) || u<=0f || !u.isFinite())return
        val open=w[14]==3
        if((open && w[5] and 1==0) || !b.canFitScene(QUADS+reserve))return
        val cx=x+(w[2]/16.0-heroX).toFloat()*u
        val cy=y+(w[3]/16.0-heroY).toFloat()*u
        if(!cx.isFinite() || !cy.isFinite())return
        val dark=0xff231934.toInt()
        val ivory=0xfffff3ce.toInt()
        val seam=if(open)0xff87ffe6.toInt() else 0xffffb455.toInt()
        val shell=when(w[11]){
            1,8 -> 0xff9ec660.toInt()
            2,7,9 -> 0xffc99be5.toInt()
            5,10 -> 0xffff8572.toInt()
            else -> 0xff7ac3e3.toInt()
        }
        val q=u/16f
        for(side in -1..1 step 2){
            val ax=cx+side*q*if(open)15f else 11f
            val edge=ax-side*q*3f
            b.rect(ax-4*q,cy-5*q,ax+4*q,cy+5*q,dark)
            b.rect(ax-2*q,cy-8*q,ax+2*q,cy+8*q,dark)
            b.gradient(ax-3*q,cy-4*q,ax+3*q,cy+4*q,shell,dark)
            b.rect(ax-q,cy-7*q,ax+q,cy-4*q,shell)
            b.rect(ax-q,cy+4*q,ax+q,cy+7*q,shell)
            b.rect(edge-q,cy-4*q,edge+q,cy,seam)
            b.rect(edge+side*2*q-q,cy,edge+side*2*q+q,cy+4*q,seam)
            b.rect(edge-q,cy-4*q,edge+q,cy-2*q,ivory)
        }
    }
}
