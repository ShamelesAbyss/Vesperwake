// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Pip peeks over the west leaf. The coil clears even the tall gold
 * glint at y=6. Leave y=10 and below to the cyan Wax star. */
internal object ButtonMouse {
    const val QUADS=24
    private const val INK=0xff17152f.toInt()
    private const val FUR=0xff736698.toInt()
    private const val PEACH=0xffffb28f.toInt()
    private const val CREAM=0xffffebc5.toInt()
    private const val AMBER=0xffffac32.toInt()

    fun draw(b:LumenQuadBatch,x:Float,y:Float,u:Float,time:Long) {
        val p=u/24f
        fun stroke(l:Float,t:Float,r:Float,d:Float,top:Int,base:Int=top) {
            b.gradient(x+l*p,y+t*p,x+r*p,y+d*p,top,base)
        }
        // A double ear flick, then a long listen. Time zero is the
        // reduced-motion pose. Eyes, paws and moss never blink away.
        val flick=when((time/5).toInt() and 15) {
            3,5,8 -> .5f
            4,7 -> 1f
            else -> 0f
        }
        val tip=flick*.5f
        // The striped tail curls back inside itself above the geode.
        stroke(10f,4f,22f,5.75f,FUR,INK)
        stroke(21f,1f,23f,5f,PEACH,INK)
        stroke(16f,0f,22f,1.5f,0xffbaa2ce.toInt(),FUR)
        stroke(15f,.75f,17f,3.75f,FUR,INK)
        stroke(16f,2.25f,19.5f+tip,3.75f,PEACH,0xffb36672.toInt())
        stroke(18f,0f,20f,1.5f,CREAM,PEACH)
        stroke(17f,4f,19f,5.75f,PEACH,0xffac5a6d.toInt())

        for(side in -1..1 step 2) {
            val cx=8f+side*3.25f
            val t=if(side<0)flick else tip
            stroke(cx-1.75f,t,cx+1.75f,t+5f,0xffb19ed1.toInt(),INK)
            stroke(cx-2.5f,t+.9f,cx+2.5f,t+4.5f,FUR,INK)
            stroke(cx-1.35f,t+1.25f,cx+1.35f,t+3.75f,PEACH,0xff91466a.toInt())
        }
        // Velvet hood, two lamp eyes and a cream blaze down to the nose.
        stroke(5f,2.75f,11f,8.75f,FUR,INK)
        stroke(3.5f,4f,12.5f,8f,0xff47375f.toInt(),INK)
        stroke(4.5f,6.75f,11.5f,8.5f,CREAM,0xffbd8092.toInt())
        stroke(5f,4.5f,7f,6.5f,0xffffde66.toInt(),AMBER)
        stroke(9f,4.5f,11f,6.5f,0xffffde66.toInt(),AMBER)
        stroke(7.25f,5.5f,8.75f,7.5f,FUR,CREAM)
        stroke(7f,6.5f,9f,7.75f,0xffb74764.toInt(),INK)
        // Paws and a two-leaf parcel in the same greens as fresh moss.
        stroke(4f,8f,6f,9.75f,PEACH,0xff7f485f.toInt())
        stroke(10f,8f,12f,9.75f,PEACH,0xff7f485f.toInt())
        stroke(6f,8f,10f,10f,0xff67de9b.toInt(),0xff115343.toInt())
        stroke(8f,7.75f,10f,9.75f,0xffd3ff86.toInt(),0xff4baa51.toInt())
    }
}
