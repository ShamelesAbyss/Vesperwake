// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Shuttle sits over the left petal. Keep the right-hand glint, its
 * drifting mote and the air above this tile completely clear. */
internal object ShuttleMoth {
    private const val INK=0xff14172d.toInt()
    private const val SILK=0xffe6fff0.toInt()
    private const val HONEY=0xffffb453.toInt()

    fun draw(b:LumenQuadBatch,x:Float,y:Float,u:Float,time:Long) {
        val p=u/24
        val cx=x+7*p
        // Waylights passes zero on reduced motion. Rest with both wings
        // spread and hold the eyes and thread still throughout the beat.
        val fold=when((time/4).toInt() and 7) {
            2,5 -> .5f
            3,4 -> 1f
            else -> 0f
        }
        val tuck=fold*.7f
        val dip=fold*.75f
        // The folded rim catches a little of the orchid's violet light.
        val rim=when(fold) {
            0f -> 0xff72e9c6.toInt()
            .5f -> 0xff81dcd4.toInt()
            else -> 0xff96cde4.toInt()
        }
        // Preserve a whole display pixel at Waylights' smallest zoom.
        val hair=maxOf(1f,p)
        val eye=maxOf(1f,p*1.15f)
        val arc=maxOf(1.5f,1f/p)
        for(d in -1..1 step 2) {
            fun wing(l:Float,t:Float,r:Float,h:Float,top:Int,base:Int=top) {
                b.gradient(cx+(if(d<0)-r else l)*p,y+t*p,
                    cx+(if(d<0)-l else r)*p,y+(t+h)*p,top,base)
            }
            // Swallowtails and the sea-green leading edge of each forewing.
            wing(1f,4f,4.1f,2.75f,INK,0xff286c7d.toInt())
            wing(2f,6.25f,3.3f,1.75f,0xff5ce3c0.toInt(),0xff19556a.toInt())
            wing(1f,2.2f,5.7f-tuck,3.55f,0xff235d6b.toInt(),INK)
            wing(2.6f,1f+dip,6.8f-tuck,3.7f,0xff206677.toInt(),0xff0a1e35.toInt())
            wing(3.7f-tuck,dip,6.35f-tuck,1.4f,rim,0xff277c82.toInt())
            // Mirrored open crescents travel with the leading edge.
            wing(3f-tuck,1.6f+dip,5f-tuck,1f,SILK)
            wing(5f-arc*.5f-tuck,2.4f+dip,5f+arc*.5f-tuck,arc,SILK)
            wing(3f-tuck,3.75f+dip,5f-tuck,1f,SILK)
            wing(1.15f,0f,2.1f,2.6f,0xffffcf79.toInt(),INK)
        }
        // A doubled stitch leads from the abdomen to the open flower.
        b.rect(cx-.5f*hair,y+6*p,cx+.5f*hair,y+10*p,SILK)
        b.rect(cx+.5f*hair,y+10*p-hair,cx+3*p,y+10*p,SILK)
        b.gradient(cx-p,y+4.8f*p,cx+p,y+7*p,0xffffe695.toInt(),0xffbd654e.toInt())
        b.gradient(cx-1.8f*p,y+2*p,cx+1.8f*p,y+5*p,0xff402343.toInt(),INK)
        b.rect(cx-.55f*hair-eye,y+3*p,cx-.55f*hair,y+3*p+eye,HONEY)
        b.rect(cx+.55f*hair,y+3*p,cx+.55f*hair+eye,y+3*p+eye,HONEY)
    }
}
