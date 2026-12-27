// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.LightField
import kotlin.math.abs
import kotlin.math.floor

/** First Light Below. HZN1 alone certifies the restored hoist. The local
 * raster can veto stale fittings, never discover an address or grant aid. */
internal object PitHoist {
    private const val KEEP=384
    private const val PLAIN=24
    private const val FINE=32

    fun draw(b:LumenQuadBatch,road:WaterRoad?,cells:IntArray,field:ByteArray?,light:LightField?,
             left:Int,top:Int,cols:Int,px:Double,py:Double,ox:Float,oy:Float,u:Float,tick:Long,budget:Int) {
        val survey=road?.sites ?: return
        val place=survey.current ?: return
        if(place.code!='8' || survey.mask and 128==0 || road.session<=0 || !road.expedition ||
            !b.artReady || !b.canFitScene(KEEP+PLAIN) || !NightHeading.inBounds(place.x,place.y))return
        val marks=road.landmarks
        var i=0
        while(i<marks.size && marks[i].slot!=7)i++
        val lip=marks.getOrNull(i) ?: return
        if(!lip.known || !lip.restored || lip.x!=place.x || lip.y>=place.y)return
        val roots=road.scenery ?: return
        val wild=road.wild ?: return
        if(roots.p.size!=28 || roots.p[0]!=RootsPanel.QUERY || roots.dead || roots.geology.size!=112 ||
            wild.size!=28 || wild[0]!=0x574c4431 || wild[14]!=0 || wild[26]==90 || wild[24] !in 0..3)return
        if(field==null || light==null || cols !in 5..96 || light.width!=cols || light.height !in 4..64 ||
            light.left!=left || light.top!=top || cells.size!=cols*light.height || field.size!=2*cells.size ||
            !ox.isFinite() || !oy.isFinite() || !u.isFinite() || u<12f || !px.isFinite() || !py.isFinite() ||
            abs(floor(px)-place.x)>4 || abs(py+.72-place.y)>3)return
        val cx=floor(px).toInt()-left
        val cy=floor(py).toInt()-top
        val centre=place.x-left
        val base=place.y-top
        if(cx !in 0 until cols || cy !in 0 until light.height || centre !in 2 until cols-2 ||
            base !in 3 until light.height || cells[cy*cols+cx]!=0 || field[cy*cols+cx].toInt()!=0 ||
            light.at(cx+left,cy+top)<=0)return

        // Test both uprights before emitting either. A flag can lag a removed
        // WALL by a few ticks. Packed faces use the soil painter's player anchor.
        val faces=roots.geology
        for(side in -2..2 step 4) {
            val col=centre+side
            val foot=base*cols+col
            val bed=field[foot].toInt() and 255
            val cap=foot-3*cols
            // A concealed natural vein looks like stone. A placed lamp
            // has no bed tag and can never bear a weight.
            val footing=when(bed and 7) {
                3 -> cells[foot]==3
                4 -> bed!=4 && cells[foot] in 3..4
                else -> false
            }
            if(!footing || cells[cap]!=3 || field[cap].toInt()!=3)return
            val c=col-cx+8
            for(h in 1..2) {
                val at=foot-h*cols
                val r=base-h-cy+12
                if(cells[at]!=0 || field[at].toInt()!=0 || c !in 0..15 || r !in 0..27 ||
                    (faces[c*7+r/4] ushr (8*(r%4))) and 255 !in 18..22)return
            }
        }
        val fine=budget>=1600 && b.canFitScene(KEEP+FINE)
        for(side in -2..2 step 4) {
            val col=centre+side
            if(AmberSteps.visible(cells,field,light,cx,cy,col,base-1) &&
                AmberSteps.visible(cells,field,light,cx,cy,col,base-2))
                wheel(b,ox+col*u,oy+(base-2)*u,u/16,side>0,tick,fine)
        }
    }

    // Two mirrored brass drums. The mint axle echoes the restored surface
    // crane. All fittings stay on the two plank faces, behind the hero.
    private fun wheel(b:LumenQuadBatch,x:Float,y:Float,p:Float,east:Boolean,tick:Long,fine:Boolean) {
        fun bar(a:Int,t:Int,w:Int,h:Int,top:Int,bottom:Int=top) {
            val l=if(east)16-a-w else a
            b.gradient(x+l*p,y+t*p,x+(l+w)*p,y+(t+h)*p,top,bottom)
        }
        val iron=0xff201c32.toInt()
        val brass=0xffffce79.toInt()
        val patina=0xff387278.toInt()
        val mint=0xff96f8cf.toInt()
        val copper=0xffa34e29.toInt()
        // Leather return and brass load line behind the wheel.
        bar(2,7,3,20,iron)
        bar(11,7,3,20,iron)
        bar(3,9,1,17,brass,copper)
        bar(12,9,1,17,copper,brass)
        bar(1,24,14,5,iron)
        bar(2,25,12,2,brass,copper)
        // A stepped bronze rim with a dark axle seat.
        bar(1,4,14,8,iron)
        bar(4,1,8,14,iron)
        if(fine)bar(2,2,12,12,iron)
        bar(2,5,12,6,brass,copper)
        if(fine)bar(3,3,10,10,brass,copper)
        bar(5,2,6,12,brass,copper)
        bar(5,5,6,6,iron,patina)
        bar(7,7,2,2,mint)
        if(fine) {
            bar(6,25,4,3,mint,patina)
            val phase=if(tick<=0)0 else (tick%144/18).toInt()
            val notch=notches[phase]
            bar(notch ushr 4,notch and 15,2,2,0xfffff4cb.toInt())
        }
    }

    private val notches=intArrayOf(0x72,0xa4,0xc7,0xaa,0x7c,0x4a,0x27,0x44)
}
