// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.sin

/** Visual projection of active cabin services. The Market receipt owns all offers. */
internal object LanternHouse {
    fun next(n:Int)=when(n){
        0->"Stow 1 board in Loft for Wick"
        1->"2 boards bring Ivy the healer"
        2,3->"4 boards bring Bran the builder"
        4,5->"6 boards bring regular deliveries"
        else->"Supplied   /   Bank stock protected"
    }
    fun greeting(n:Int,life:Int)=when {
        n>=2 && life<100 -> "Ivy   /   I can mend up to 70 life"
        n==6 -> "Bran   /   The supply boat came in"
        n>=4 -> "Bran   /   I pay 120C per log"
        n>=2 -> "Ivy   /   Come see me if you get hurt"
        n==1 -> "Wick   /   My lamps cost 25C here"
        else -> "Open Loft and stow a board for Wick"
    }

    // The two free bays flank the player. Ivy takes the counter from Bran
    // while the player is injured. Draw at most 34 rectangles per person.
    fun draw(b:LumenQuadBatch,x:Float,floor:Float,u:Float,tick:Long,n:Int,life:Int) {
        val ink=0xff251c39.toInt()
        val brass=0xffffb95b.toInt()
        val ivory=0xffffe4ac.toInt()
        val jade=0xff8af5cd.toInt()
        val phase=(tick%180)*.034906585f
        val s=u/18f
        for(index in 0 until if(n==1)1 else 2) {
            val left=index==0
            val smith=!left && n>=4 && life==100
            val healer=!left && !smith
            val cloth=if(left)0xff895182.toInt() else if(smith)0xffbd644d.toInt() else 0xff338884.toInt()
            val edge=if(left)0xffef91af.toInt() else if(smith)brass else jade
            val skin=if(smith)0xffc57e56.toInt() else 0xfff2b481.toInt()
            val center=x+if(left)-u else u
            val breath=if(sin(phase*2+index)>.28f)1 else 0
            val blink=(tick+index*47)%160<6
            fun block(l:Int,h:Int,w:Int,d:Int,tint:Int) {
                val a=center+(if(left)l else -l-w)*s
                val t=floor-(h+d)*s
                b.rect(a,t,a+w*s,t+d*s,tint)
            }
            // Boots, travelling coat, trim, sash and clasp.
            block(-5,0,11,2,ink);block(-4,1,3,2,brass);block(2,1,3,2,brass)
            block(-6,2,12,10,ink);block(-5,3,10,9,cloth);block(-5,3,10,1,edge)
            block(-4,6,9,2,ink);block(0,6,2,2,brass);block(-6,9,12,4+breath,ink)
            block(-5,9,11,3+breath,cloth);block(-3,11+breath,7,2,edge)
            // Face, near eye and headwear.
            block(-5,13+breath,11,8,ink);block(-2,13+breath,7,5,skin)
            block(-3,15+breath,2,4,cloth);block(3,14+breath,1,if(blink)1 else 2,ink)
            block(-5,18+breath,11,3,cloth);block(-4,20+breath,8,2,edge)
            block(-6,17+breath,13,2,if(smith)brass else edge)
            block(-3,18+breath,2,2,ivory)
            block(4,9+breath,3,2,skin)
            when {
                left -> {
                    val lift=if(sin(phase*3)>.35f)1 else 0
                    block(6,6+lift,1,5,brass);block(4,3+lift,5,5,ink)
                    block(5,4+lift,3,3,brass);block(6,5+lift,1,2,ivory)
                    block(4,3+lift,5,1,brass);block(4,7+lift,5,1,brass)
                }
                healer -> {
                    block(-2,17+breath,5,1,ivory);block(0,15+breath,1,5,ivory)
                    block(5,7,4,3,ink);block(6,8,2,4,jade);block(5,11,3,1,ivory)
                }
                else -> {
                    block(-1,12+breath,6,2,ink);block(-1,11+breath,4,2,ink)
                    block(6,6,1,8,brass);block(4,12,5,3,ink);block(4,13,5,1,ivory)
                }
            }
        }
        if(n==6) {
            val h=floor-u*1.79f
            for(i in -2..2) {
                val px=x+i*u*.47f
                val py=h+sin(phase*2+i)*s
                b.rect(px-1.5f*s,py,px+1.5f*s,py+3*s,ink)
                b.rect(px-s,py+s,px+s,py+2*s,if(i%2==0)ivory else jade)
            }
        }
    }
}
