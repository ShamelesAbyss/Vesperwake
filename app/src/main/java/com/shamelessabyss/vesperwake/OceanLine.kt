// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.sin

/** Optional art below the admitted float. Rust selects the sea, offer and
 * timing. The animation clock only moves fins, light and slack on the hook. */
internal object OceanLine {
    private const val AURORA=1 shl 17
    private const val DREAD=2 shl 17
    private const val SEA=AURORA or DREAD
    private const val LATE=1 shl 19
    private const val DARK=1 shl 20
    private const val FULL=1 shl 21
    private const val BAIT=2048
    private const val BITE=1024
    private const val CAST=512
    private const val BANK=256

    fun present(f:Int)=f and BANK!=0 && (f and SEA==AURORA || f and SEA==DREAD)

    fun title(p:IntArray):String {
        val f=p[27]
        val sea=if(f and SEA==AURORA)"Auroral Sea" else "Dreadtide"
        val phase=when {
            f and BITE!=0 -> if(f and LATE==0)"First bite" else "Late bite"
            f and CAST!=0 -> "Line out"
            else -> "Life "+p[7]
        }
        return "$sea   /   $phase"
    }

    fun hint(p:IntArray):String {
        val f=p[27]
        val aurora=f and SEA==AURORA
        return when {
            f and BAIT==0 -> "Bring 1 moss per catch"
            f and FULL!=0 -> if(aurora)"Net needs room for 2 Lumen" else "No room for copper ore"
            f and DARK!=0 -> "Reel once for light, then cast again"
            (3..6).any { p[it]==174 } -> "Net the shoal now for 1 moss"
            (3..6).any { p[it]==175 } -> "Haul copper ore for 1 moss + 1 Lumen"
            f and BITE!=0 && aurora -> "Shoal gone   /   Reel for 1 Lumen"
            f and BITE!=0 && f and LATE!=0 -> "Check your pack before hauling"
            aurora -> "Net at first bite for 2 Lumen"
            else -> "Wait for late bite   /   1 moss + 1 Lumen"
        }
    }

    fun draw(f:Int,b:LumenQuadBatch,x:Float,y:Float,u:Float,tick:Long) {
        if(!present(f) || f and CAST==0 || u<=0f || !b.canFitScene(15))return
        val a=(tick%180)*.034906585f
        val late=f and LATE!=0
        val bite=f and BITE!=0
        val deep=0xff211f3f.toInt()
        val gold=0xffffd790.toInt()
        fun dot(l:Float,t:Float,w:Float,h:Float,color:Int) {
            b.rect(x+l*u,y+t*u,x+(l+w)*u,y+(t+h)*u,color)
        }
        // Every glyph fits within the two-cell shaft validated by Rust.
        if(f and SEA==AURORA) {
            val bright=bite && !late
            val scale=if(bright)0xff7bfce2.toInt() else 0xff5a8cac.toInt()
            repeat(3) { i->
                val pulse=sin(2*a+i*1.91f)
                val dir=if(i==1)-1f else 1f
                val fx=.17f*pulse
                val fy=(if(bright).26f else .84f)+i*.37f+sin(a+i)*.067f
                dot(fx-.17f,fy-.09f,.34f,.18f,deep)
                dot(fx-.12f,fy-.065f,.24f,.113f,scale)
                dot(fx-.22f*dir-.05f,fy-.087f,.1f,.173f,scale)
                dot(fx-.08f,fy-.13f,.12f,.06f,scale)
                dot(fx+.10f*dir-.036f,fy-.047f,.072f,.076f,if(bright)gold else deep)
            }
        } else {
            val lit=f and DARK==0
            val haul=lit && late
            val sway=sin(a*2f)*.07f
            val h=if(haul).76f else 1.49f
            val copper=if(haul)0xffff9563.toInt() else 0xff9c6263.toInt()
            val line=if(lit)gold else 0xff897c93.toInt()
            // Weighted hook and riveted wreck plate, drawn without a new entity.
            repeat(5) { i->dot(-.026f+i*sway/4,.07f+i*(h-.10f)/5,.052f,(h-.10f)/5,line) }
            dot(-.22f+sway,h-.10f,.44f,.29f,deep)
            dot(-.18f+sway,h-.057f,.36f,.20f,copper)
            dot(-.054f+sway,h-.065f,.108f,.21f,deep)
            for(d in -1..1 step 2) {
                dot(.116f*d+sway-.03f,h+.007f,.06f,.06f,line)
                val rise=((tick+if(d<0)17 else 0)%47)/47f
                dot(d*.31f+sway,h-.39f*rise,.053f,.05f,0xc789cfe0.toInt())
            }
        }
    }
}
