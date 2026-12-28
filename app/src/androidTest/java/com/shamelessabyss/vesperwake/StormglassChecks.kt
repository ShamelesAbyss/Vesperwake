// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

internal object StormglassChecks {
    private fun page(width:Int,side:Int,life:Int)=IntArray(28).apply {
        this[13]=0x53544731
        this[14]= -231
        this[15]= -12
        this[16]=side
        this[17]=this[14]+(width-1)*side
        this[18]=this[17]*64+32+side*6
        this[19]=this[15]*64+26
        this[20]=life
        repeat(width) { this[21+it]=if(it%2==0)972 else 250 }
    }

    fun verify() {
        val source=page(2,1,12)
        check(Stormglass.read(IntArray(28))==null && Stormglass.read(source.copyOf(27))==null)
        for((index,value) in listOf(13 to 0,14 to Int.MAX_VALUE,15 to 4096,16 to 0,
            16 to Int.MIN_VALUE,17 to -231,17 to -223,18 to Int.MIN_VALUE,19 to 0,
            20 to 0,20 to 13,21 to 249,22 to 1001,23 to 1))
            check(Stormglass.read(source.copyOf().apply { this[index]=value })==null)
        val east=LumenQuadBatch(52,12)
        val west=LumenQuadBatch(52,12)
        val dry=LumenQuadBatch(51,12)
        fun paint(b:LumenQuadBatch,arc:Stormglass,animate:Boolean=true,cx:Double= -230.5) {
            b.clear()
            arc.draw(b,360f,260f,cx,-11.5,32f,animate)
            check(b.dropped==0 && b.count<=40)
        }
        val light=Stormglass.Cue()
        val fresh=checkNotNull(Stormglass.read(source))
        check(light.hear(1,202,fresh,true) && !light.hear(1,202,fresh,true))
        check(!light.hear(2,202,fresh,false) && !light.hear(2,202,fresh,true))
        check(light.hear(3,202,fresh,true))
        for(width in 2..7) {
            var still:FloatArray?=null
            for(life in 12 downTo 1) {
                val arc=checkNotNull(Stormglass.read(page(width,1,life)))
                check(arc.span==width && !light.hear(3,214L-life,arc,true))
                paint(east,arc)
                paint(west,checkNotNull(Stormglass.read(page(width,-1,life))))
                check(east.count==west.count && east.count>0)
                for(i in 0 until east.count) {
                    val j=i*16
                    val a=east.floats
                    val b=west.floats
                    // The fork is symmetric. Match its two arms in reverse.
                    val k=if(i>=east.count-4) (east.count-4+((i-east.count+4) xor 2))*16 else j
                    check(abs(a[j]+b[k+2]-720f)<.01f && abs(a[j+2]+b[k]-720f)<.01f)
                    check(a[j+1]==b[k+1] && a[j+3]==b[k+3])
                }
                paint(east,arc,false)
                val copy=east.floats.copyOf(16*east.count)
                if(still==null)still=copy else check(still.contentEquals(copy))
                paint(east,arc,cx=0.0)
                check(east.count==0)
                if(width==7) {
                    paint(dry,arc)
                    check(dry.count==0)
                }
            }
        }
        check(!light.hear(4,120,Stormglass.read(page(2,1,7)),true))
        check(light.hear(4,140,fresh,true))
    }
}
