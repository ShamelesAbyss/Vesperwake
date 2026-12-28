// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Gold binds the barb. Turquoise runs back along the links as speed is spent.
 * The quarry can pass under either boot, so bearing is never a target filter. */
internal object WingoverLine {
    const val LIMIT=22
    fun draw(b:LumenQuadBatch,body:TrailPose,quarry:PatrolMember,rest:Int,left:Boolean,
             sx:Float,sy:Float,mx:Float,my:Float,cx:Double,cy:Double,u:Float) {
        if(rest !in 1..15 || body!=Wingover.pose(rest) || !b.artReady ||
            !b.canFitScene(LIMIT) || u !in 1f..2048f || !sx.isFinite() || !sy.isFinite())return
        val s=u/32
        val tipX=sx+(if(left)-s else s)*(WingoverArt.tipX(body)+.5f)
        val tipY=sy+s*(WingoverArt.tipY(body)+.5f)
        val x=mx+((quarry.x-cx)*u).toFloat()
        val y=my+((quarry.y-cy)*u).toFloat()
        if(x !in 0f..2*mx || y !in 0f..2*my || y-sy !in 0f..6f*u ||
            kotlin.math.abs(x-sx)>6*u)return
        // As the hook clears the hunter, draw in the loose end from below.
        val slack=(9-rest).coerceAtLeast(0)
        for(i in 0..9) {
            val t=i/9f
            val q=1-t
            val a=tipX*q+x*t
            val d=tipY*q+y*t+q*t*(12+slack*7)*s
            val glow=i==((rest-1)*9/14)
            val w=if(glow)2.5f else if(i%2==0)1.5f else 1f
            b.rect(a-(w+1)*s,d-2*s,a+(w+1)*s,d+2*s,0xe1241a39.toInt())
            b.rect(a-w*s,d-s,a+w*s,d+s,when {
                glow->0xfffff6cb.toInt()
                i*14<9*(rest-1)->0xffffb554.toInt()
                else->0xff61dfdc.toInt()
            })
        }
        // The little barbs always meet on the actual actor, not on a lock.
        for(side in -1..1 step 2) {
            val a=x+side*4*s
            b.rect(a-s,y-4*s,a+s,y,0xfffdce77.toInt())
        }
    }
}
