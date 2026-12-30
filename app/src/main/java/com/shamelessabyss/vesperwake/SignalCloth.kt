// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.*

/** The nine houses fly the same coral and sea-green stripes. Their devices
 * are woven through both colours so a silhouette can be read without hue.
 * The spare end of the Sailstep row is dressed once on atlas upload. */
internal object SignalCloth {
    private const val X=1770
    private const val Y=468
    private const val DX=30
    private const val DY=24
    private const val COLS=6
    private const val W=24
    private const val H=16

    // Nine stitches across. Rows run from the hoist's top hem down.
    private val crests=arrayOf(
        // Swallow, honeycomb, wheel, lamp, fish, sail, twin towers, hook, arch.
        intArrayOf(0x101,0x183,0x1c7,0x0fe,0x07c,0x038,0x06c,0x0c6,0x082),
        intArrayOf(0x038,0x06c,0x0c6,0x183,0x193,0x183,0x0c6,0x06c,0x038),
        intArrayOf(0x07c,0x0d6,0x111,0x111,0x1ff,0x111,0x111,0x0d6,0x07c),
        intArrayOf(0x038,0x028,0x0fe,0x044,0x054,0x054,0x044,0x0fe,0x038),
        intArrayOf(0x004,0x08e,0x1ff,0x0fd,0x07e,0x0fc,0x1f8,0x080,0x000),
        intArrayOf(0x010,0x018,0x01c,0x05e,0x0df,0x010,0x1ff,0x0fe,0x07c),
        intArrayOf(0x082,0x1c7,0x145,0x147,0x1ff,0x1c7,0x145,0x145,0x1c7),
        intArrayOf(0x038,0x028,0x038,0x010,0x016,0x017,0x013,0x01e,0x00c),
        intArrayOf(0x000,0x038,0x0fe,0x1ff,0x1c7,0x183,0x183,0x183,0x1c7)
    )

    fun install(sheet:ByteArray):Boolean {
        val right=X+DX*COLS
        if(GroundCover.endX>X || right>TrailSheet.WIDTH || Y+DY*2>TrailSheet.HEIGHT ||
            sheet.size!=TrailSheet.WIDTH*TrailSheet.HEIGHT*4)return false
        for(p in TrailPose.entries)if(p!=TrailPose.NORMAL && TrailSheet.top(p)+50>Y &&
            TrailSheet.left(p)+34>X && TrailSheet.left(p)-2<right)return false
        for(y in Y until Y+DY*2) {
            val base=y*TrailSheet.WIDTH
            for(i in (base+X)*4 until (base+right)*4)if(sheet[i]!=0.toByte())return false
        }
        for(slot in 0..9) {
            val ox=X+slot%COLS*DX+2
            val oy=Y+slot/COLS*DY+2
            // A dark woven fold where the cloth rolls back over the staff.
            for(x in 0 until W) {
                val wave=cos((x-1)*.47)
                for(y in 0 until H) {
                    val tail=slot==9
                    if(tail && (x>=8 || y>=4 || x>7-y))continue
                    val value=when {
                        tail -> if(y==0)251 else if(y==3)84 else 192-x*6
                        y==0 || y==H-1 -> if(x%3==0)255 else 148
                        x==0 || x==2 -> 84
                        x==1 -> 252
                        x in 4..16 && y in 1..13 && abs(x-10)+abs(y-7)<=7 ->
                            if(x in 6..14 && y in 3..11 && crests[slot][y-3] and (1 shl (14-x))!=0)255 else 55
                        y==7 || y==8 -> if(x%2==0)150 else 200
                        else -> (191+40*wave+if((x+y)%2==0)12 else 0).roundToInt()
                    }
                    val i=((oy+y)*TrailSheet.WIDTH+ox+x)*4
                    sheet[i]=value.toByte()
                    sheet[i+1]=value.toByte()
                    sheet[i+2]=min(255,value+(255-value)/3).toByte()
                    sheet[i+3]=(-1).toByte()
                }
            }
        }
        for(cut in Joint.entries)cut.ink(sheet)
        return true
    }

    // Two vacant 30 × 24 cells at the foot of the pennant plate.
    // Leave two texels at every outside edge and between adjacent cuts.
    // The same lamp and fog gradients still shade the whole beam.
    enum class Joint(val x:Int,val y:Int,private val lines:Array<String>) {
        BEAM(0,0,arrayOf(
            "eeeeeeeaeeeeeeeeeeaeeeeeee",
            "87333336544444444653333378",
            "4ddcbbcdbaabddbaabdcbcbcd4",
            "5d52a9bba56375365abb9a25d5",
            "5b33cb9853cc8bcc3589bc33b5",
            "388899877468aa864778998883",
            "22455644543233234544655422",
            "11111111111111111111111111")),
        PAIL(0,10,arrayOf(
            "dbbbbaabbbaabd",
            "96116116116116",
            "bb67ea5cf96bc3",
            "8478ca3ae749b2",
            "8468ca38e729a2",
            "9358a939d52872",
            "a2247336621541",
            "eeeeedadccbbb9",
            "98549849744884",
            "32123212321221")),
        PLATE(16,10,arrayOf(
            "3bbbbbbba2",
            "beaa676ac6",
            "d95211258a",
            "c538bc7347",
            "931ceca417",
            "9319da5417",
            "a724754327",
            "a854111467",
            "5875324654",
            "1122212211")),
        POST(30,0,arrayOf(
            "9877777662","ea998998a3","a645743472","d955863582",
            "da65953882","ba55875861","b954676741","b754444761",
            "e55a86a873","a88a876852","8458546742","d996855642",
            "da66955963","db53946952","ab56865a52","b865777831",
            "9954455631","7645544742","dba9899a63","7543334341")),
        COLLAR(42,0,arrayOf(
            "faa99882","57888762","ba467852","b4478531",
            "b5367531","b5356531","a6455441","a7455541",
            "fdaa9997","85476632","aa8a8875","73335321",
            "ea474842","b6467742","b6457752","b6457652",
            "a6467642","a5356542","fdba9985","75444332")),
        CHAIN(52,0,arrayOf(
            "3922","9cb2","b422","6ca1","24b1","8b51","b421","7ba1","33a1","7872",
            "3922","9cb2","b422","6ca1","24b1","8b51","b421","7ba1","33a1","7872"));
        private val left=X+4*DX+2+x
        private val top=Y+DY+2+y
        private val u=left*TrailSheet.U
        private val v=top*TrailSheet.V
        private val right=(left+lines.first().length)*TrailSheet.U
        private val bottom=(top+lines.size)*TrailSheet.V

        fun ink(sheet:ByteArray) {
            for((row,line) in lines.withIndex())for(i in line.indices) {
                val z=line[i].digitToInt(16)
                val p=((top+row)*TrailSheet.WIDTH+left+i)*4
                sheet[p]=(75+z*12).toByte()
                sheet[p+1]=(75+z*12).toByte()
                sheet[p+2]=(90+z*11).toByte()
                sheet[p+3]=(-1).toByte()
            }
        }

        fun bind(b:LumenQuadBatch,index:Int) {
            val i=index*16
            b.floats[i+4]=u
            b.floats[i+5]=v
            b.floats[i+6]=right
            b.floats[i+7]=bottom
            b.flags[index]=LumenQuadBatch.TEX_SURVEYOR
        }
    }

    /** Two stripes and two moving tails replace the same four plain cuts.
     * No extra commands, colour choices or persistent landmark state. */
    fun stripe(b:LumenQuadBatch,slot:Int,lower:Boolean,tail:Boolean,
               left:Float,top:Float,right:Float,bottom:Float,tint:Int) {
        val cut=if(tail)9 else slot
        val l=(X+cut%COLS*DX+2)*TrailSheet.U
        val t=(Y+cut/COLS*DY+2+if(!tail && lower)8 else 0)*TrailSheet.V
        b.textured(left,top,right,bottom,l,t,l+(if(tail)8 else W)*TrailSheet.U,
            t+(if(tail)4 else H/2)*TrailSheet.V,tint,LumenQuadBatch.TEX_SURVEYOR)
    }
}
