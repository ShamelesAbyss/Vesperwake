// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** A measured section through one shale hall. Coordinates are solid world rows,
 * never projected screen offsets. A missing shoulder is open to other artwork. */
internal class Chorusglass private constructor(val x:Int,val y:Int,private val low:Int,
    private val high:Int,private val levels:Int,val roofLights:Int,val floorLights:Int,
    val iron:Int,val lamps:Int,val stage:Int,val phase:Int) {

    fun roof(i:Int):Int {
        val n=when(i) {
            in 0..6->low ushr (4*i)
            in 7..12->high ushr (4*(i-7))
            else->0
        } and 15
        return if(n==0)Int.MIN_VALUE else y-9-n
    }
    fun floor(i:Int):Int {
        val n=if(i in 0..12)(levels ushr (2*i)) and 3 else 0
        return if(n==0)Int.MIN_VALUE else y+n-2
    }

    fun ringsAfter(old:Chorusglass?):Boolean = old!=null && old.x==x && old.y==y &&
        old.lamps!=3 && lamps==3 && stage!=4 && old.stage!=4 &&
        (phase-old.phase+240)%240<=12

    val hint:String get() {
        val left="${x-2}, ${y-3}"
        val right="${x+2}, ${y-3}"
        return when {
            stage==4->"The vein has fallen silent. Mine back your lamps to clear the way out."
            iron and 0xc0!=0xc0->"The iron pair has split. Take your lamps with you to the next hall."
            stage==3->"Cut the ringing iron at $x, $y first for two iron. Mine back the low lamp to leave."
            stage==2->"Both lamps sing. Stand beside the iron on level ground with a clear swing at $x, $y. Leave its twin intact."
            stage==1->"Hang one more Lumen at ${if(lamps==1)right else left}. Keep the iron pair intact."
            else->"Stand between the sockets. Hang a Lumen at $left and another at $right before mining the iron pair."
        }
    }

    companion object {
        fun read(p:IntArray):Chorusglass? {
            if(p.size!=28 || p[15]!=0x43485231 || p[27]!=0 ||
                p[16] !in -65536..65535 || p[17] !in -4096..4095 ||
                p[18] ushr 28!=0 || p[19] ushr 24!=0 || p[20] ushr 26!=0 ||
                p[21]==0 || p[24] !in 0..3 || p[25] !in 0..4 || p[26] !in 0..239)return null
            // A dormant Hollow Sun mural can share its wall. Its live seam
            // retains priority. Never combine readings from different ticks.
            if(p[0]!=0 && (p[0]!=0x53554e31 || p[3]!=0 || p[7]!=p[26] ||
                p[1] !in -65536..65535 || p[2] !in -4096..4095 ||
                p[4]!=0 || p[5]!=0 || p[6]!=0 || p[8]!=0))return null
            val hall=Chorusglass(p[16],p[17],p[18],p[19],p[20],p[21],p[22],p[23],p[24],p[25],p[26])
            var span=0
            for(i in 0..12) {
                val missing=hall.roof(i)==Int.MIN_VALUE
                if(missing!=(hall.floor(i)==Int.MIN_VALUE))return null
                if(!missing) {
                    if(span!=0 && span and (1 shl (i-1))==0)return null
                    span=span or (1 shl i)
                }
            }
            if(span and 0x3f8!=0x3f8 || (p[21] or p[22] or p[23]) and span.inv()!=0)return null
            if(p[25]<3 && p[25]!=Integer.bitCount(p[24]))return null
            if(p[25]==3 && (p[24]!=3 || p[23] and 0xc0!=0xc0))return null
            return hall
        }
    }
}
