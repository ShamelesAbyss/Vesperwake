// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** A receipt for one paid reversal. Nothing here predicts contact with
 * the crystal, creates a projectile or changes the body's velocity. */
internal class Sunshot(private val x:Double,private val y:Double,private val born:Long) {
    companion object {
        const val VERB=281
        fun primary(dx:Int,dy:Int,explicit:Boolean,locked:Boolean,fresh:Boolean,worn:Int):Int =
            if(explicit && !locked && fresh && dx in -20..20 && dy in 95..100 &&
                Fletching.backdraw(worn)) VERB else 258
    }

    // A broken crown fans out from the old position. A short central
    // filament points back down through the aperture in the floor.
    fun draw(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,tick:Long) {
        if(tick<born || tick-born>10 || !b.canFitScene(14) || u !in 1f..2048f)return
        val a=(tick-born).toFloat()
        val d=u/32f
        val px=mx+((x-cx)*u).toFloat()
        val py=my+((y-cy)*u).toFloat()+u*.52f
        if(!(px in -2*u..mx*2+2*u && py in -u..my*2+2*u))return
        val alpha=(245-a.toInt()*21) shl 24
        val amber=alpha or 0xff9a43
        val gold=alpha or 0xfff4aa
        val sea=alpha or 0x7ef1e6
        b.rect(px-d*1.5f,py,px+d*1.5f,py+(19-a)*d,amber)
        b.rect(px-d*.5f,py,px+d*.5f,py+(15-a)*d,gold)
        var side=-1
        while(side<=1) {
            for(ring in 0..2) {
                val radius=5+ring*3+a*(1.1f+ring*.47f)
                val tip=py-d*(4-ring*3+a*(3-ring*.8f)-a*a*.11f)
                val center=px+side*d*radius
                b.rect(center-d,tip,center+d,tip+d*(4+ring),if(ring==1)sea else amber)
                b.rect(center-d+side*d,tip-d*2,center+d+side*d,tip+d,gold)
            }
            side+=2
        }
    }
}
