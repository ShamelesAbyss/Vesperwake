// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.LightField
import kotlin.math.abs
import kotlin.math.floor

/** Carving on the two exposed sides of a VLT1 opening. The existing coffer
 * and status glyph own the shaft. No coordinates are inferred from stone. */
internal object VaultMasonry {
    private const val KEEP=384
    const val SIMPLE=32
    const val DETAIL=64

    fun draw(b:LumenQuadBatch,v:Drystone,cells:IntArray,field:ByteArray?,light:LightField?,
             faces:IntArray?,left:Int,top:Int,cols:Int,px:Double,py:Double,ox:Float,oy:Float,
             u:Float,budget:Int) {
        if(v.stage !in 4..8 || v.family !in 1..3 || !b.artReady || !b.canFitScene(KEEP+SIMPLE) ||
            faces==null || faces.size!=112 || light==null || field==null ||
            cols !in 3..96 || light.width!=cols || light.height !in 4..64 ||
            light.left!=left || light.top!=top || cells.size!=cols*light.height ||
            field.size!=2*cells.size || u !in 12f..4096f || !ox.isFinite() || !oy.isFinite() ||
            !px.isFinite() || !py.isFinite() || !NightHeading.inBounds(v.x,v.y) ||
            abs(floor(px)-v.x)>4 || abs(floor(py)-v.y)>4)return
        val cx=floor(px).toInt()-left
        val cy=floor(py).toInt()-top
        val mid=v.x-left
        val foot=v.y-top
        if(cx !in 0 until cols || cy !in 0 until light.height || mid !in 1 until cols-1 ||
            foot !in 1 until light.height || cells[cy*cols+cx]!=0 || field[cy*cols+cx].toInt()!=0 ||
            light.at(left+cx,top+cy)<=0)return

        // Same 16x28 player-relative window as soil(). A paid panel, brace
        // or deck takes priority even where the foreground tile looks bare.
        fun reserved(c:Int,r:Int):Boolean {
            val row=r-cy+12
            val word=faces[(c-cx+8)*7+row/4]
            val face=(word ushr (8*(row%4))) and 255
            return face==14 || face>=18
        }
        // Light propagates in air, not through rock. Require the entire
        // dry, lit opening and test sight through corners before drawing.
        for(row in foot-1..foot) {
            if(reserved(mid,row) || !AmberSteps.visible(cells,field,light,cx,cy,mid,row))return
        }
        val fine=budget>=1600 && u>=16f && b.canFitScene(KEEP+DETAIL)
        for(side in -1..1 step 2) {
            val col=mid+side
            for(h in 0..1) {
                val row=foot-h
                val at=row*cols+col
                // Use the already masked tile. Never stencil exposed ore,
                // player infill or water. If the base goes, lose the cap.
                val raw=field[at].toInt() and 255
                val bed=raw ushr 3
                if(cells[at]!=3 || (raw and 7) !in 3..4 || bed!=4 && bed !in 17..20 || reserved(col,row))break
                val level=light.at(v.x,v.y-h).coerceAtMost(5)
                jamb(b,ox+col*u,oy+row*u,u/16,side<0,v.family,h==1,fine,level)
            }
        }
    }

    private fun jamb(b:LumenQuadBatch,x:Float,y:Float,p:Float,west:Boolean,guild:Int,
                     cap:Boolean,fine:Boolean,light:Int) {
        // The first pixel faces the shaft. Leave a strip of the underlying
        // geology and the entire walkable space free of paint.
        fun cut(a:Int,t:Int,w:Int,h:Int,c:Int,d:Int=c) {
            val j=if(west)16-a-w else a
            b.gradient(x+j*p,y+t*p,x+(j+w)*p,y+(t+h)*p,c,d)
        }
        val alpha=(150+20*light) shl 24
        val ink=alpha or 0x171329
        val shale=alpha or when(guild){1->0x574859;2->0x56243a;else->0x343058}
        val face=alpha or when(guild){1->0xb89b88;2->0xc05738;else->0x6e79a5}
        val rim=alpha or when(guild){1->0xf4dbc2;2->0xffb457;else->0xaccfee}
        val gem=alpha or when(guild){1->0x38ae97;2->0xed762f;else->0xb463ec}
        val spark=alpha or when(guild){1->0xacffdf;2->0xffdf76;else->0xffd9ff}
        if(cap) {
            // Chiselled capital and paired flutes. Shoulder height and
            // profile follow the guild. A bare top remains a real vein.
            val h=when(guild){1->2;2->4;else->1}
            val w=if(guild==2)13 else 11
            cut(1,h,w,5,ink)
            cut(2,h+4,8,12-h,shale,ink)
            cut(1,h,w-1,3,rim,shale)
            cut(2,h+3,8,2,face,shale)
            cut(2,h+5,2,10-h,rim,shale)
            cut(6,h+6,2,9-h,gem,shale)
            cut(1,14,10,2,face,ink)
            if(fine) {
                cut(2,h-1,4,1,face)
                cut(7,h-1,w-7,1,shale)
                cut(5,h,1,2,ink)
                cut(2,h+2,8,1,ink)
                cut(8,h+5,1,9-h,face,shale)
                cut(6,h+5,2,2,spark,gem)
                cut(1,14,6,1,rim,face)
            }
            return
        }
        // Carved recess between the coping and the stepped foot.
        cut(1,0,11,15,ink)
        cut(1,0,10,2,rim,shale)
        cut(2,2,2,10,face,shale)
        cut(1,11,10,3,face,shale)
        cut(0,14,13,2,shale,ink)
        if(fine) {
            cut(1,2,1,8,rim,shale)
            cut(2,5,2,1,ink)
            cut(10,2,1,8,shale,face)
            cut(1,11,6,1,rim)
            cut(8,11,3,1,rim,face)
            cut(7,12,1,2,ink)
            cut(11,9,2,5,shale,ink)
            cut(0,14,9,1,face)
        }
        when(guild) {
            1 -> { // Flint knapper's split point
                cut(4,3,2,4,spark,gem)
                cut(8,3,2,4,spark,gem)
                cut(5,6,4,2,gem)
                cut(6,8,2,2,spark,gem)
                if(fine)cut(5,4,1,3,rim,gem)
            }
            2 -> { // Clay kiln with an incandescent throat
                cut(4,5,6,5,face,shale)
                cut(5,3,4,3,rim,gem)
                cut(5,6,4,4,ink)
                cut(6,7,2,3,spark,gem)
                if(fine)cut(4,5,6,1,spark,face)
            }
            else -> { // Iron anvil, amethyst core
                cut(4,3,6,2,spark,gem)
                cut(5,5,4,1,gem)
                cut(6,6,2,3,spark,gem)
                cut(5,9,4,1,rim)
                if(fine)cut(4,3,2,1,rim)
            }
        }
    }
}
