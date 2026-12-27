// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Project an existing worker verdict. Never borrow HUD space or paint half a plan. */
internal object ConstructionGhost {
    fun step(batch:LumenQuadBatch,x:Float,y:Float,u:Float,direction:Int,width:Int,bottom:Int,ready:Boolean):Boolean =
        (direction==1 || direction==-1) && paint(batch,x,y,u,direction,true,width,bottom,ready)

    fun camp(batch:LumenQuadBatch,x:Float,y:Float,u:Float,width:Int,bottom:Int,ready:Boolean):Boolean =
        paint(batch,x,y,u,1,false,width,bottom,ready)

    private fun paint(b:LumenQuadBatch,x:Float,y:Float,u:Float,direction:Int,step:Boolean,
                      width:Int,bottom:Int,ready:Boolean):Boolean {
        if(u !in 8f..256f || !x.isFinite() || !y.isFinite())return false
        val next=x+direction*u
        if(minOf(x,next)<0f || maxOf(x,next)+u>width || y<(if(step)u else 0f) || y+u>bottom)return false
        val needed=if(step)18 else 12
        if(!b.canFitScene(needed))return false
        val before=b.count
        cell(b,x,y,u,ready)
        cell(b,next,y,u,ready)
        if(step)cell(b,next,y-u,u,ready)
        return b.count-before==needed
    }

    private fun cell(b:LumenQuadBatch,x:Float,y:Float,u:Float,ready:Boolean) {
        val edge=(u*.065f).coerceIn(1f,4f)
        val gap=edge*.65f
        val ink=if(ready)0xffadffda.toInt() else 0xffffa184.toInt()
        b.panel(x+gap,y+gap,x+u-gap,y+u-gap,
            if(ready)0x7036ba99 else 0x803c192e.toInt(),ink,edge)
        // Lit tread along the upper edge, or a central stop bar even without colour.
        val top=y+u*(if(ready).25f else .43f)
        b.rect(x+u*.26f,top,x+u*.74f,top+edge,if(ready)0xfff7ffd2.toInt() else ink)
    }
}
