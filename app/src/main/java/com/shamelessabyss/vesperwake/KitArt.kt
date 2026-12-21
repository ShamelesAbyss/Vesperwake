// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** The same 32 by 48 pose coordinates as HeroPixels. Read the native worn
 * mask only. A tool swing takes the hand back for the duration of the edit. */
internal fun RootsPanel.outfit(b:LumenQuadBatch,x:Float,y:Float,u:Float,left:Boolean,frame:Int,busy:Boolean):Boolean {
    val scale=u/32f
    val bob=when(frame){5,9,12,13,19->-1;18->-2;21,23->1;22->3;else->0}
    // Reflect around the original sheet pivot instead of swapping item slots.
    fun block(l:Int,t:Int,w:Int,h:Int,c:Int){
        val a=x+scale*(if(left)-l-w else l)
        val d=y+scale*(t+bob)
        b.rect(a,d,a+w*scale,d+h*scale,c,LumenQuadBatch.FLAG_CRITICAL)
    }
    fun has(id:Int)=worn and (1 shl (id-1))!=0
    val brass=0xffefae61.toInt()
    val ink=0xff211934.toInt()
    val silver=0xffaff4df.toInt()
    val ash=0xff855059.toInt()
    val dusk=0xff534369.toInt()
    val jewel=0xff59cfbf.toInt()
    if(has(21)){
        for(i in 0..3){
            block(-23+i*3,-18+i*6,5,10,if(i%2==0)silver else jewel)
            block(-23+i*3,-8+i*6,5,2,dusk)
        }
    }
    if(has(7)){
        block(-10,-20,16,4,ink)
        block(-11,-18,20,3,jewel)
        block(-11,-15,4,9,0xff2d696e.toInt())
    }
    if(has(8) || has(22)){
        block(-7,-4,14,12,if(has(22))dusk else ash)
        for(i in 0..2)block(-6,i*4-3,12-i*2,2,if(has(22))silver else brass)
    }
    if(has(9))for(i in -1..1 step 2)block(i*5-2,9,5,5,jewel)
    if(has(10))for(i in -1..1 step 2)block(i*5-2,15,7,3,brass)
    // A complete set has a linked sash with an eight-point clasp. Keep
    // the silhouette readable at rest, including reduced-motion play.
    if(has(7) && (has(8) || has(22)) && has(9) && has(10)){
        val thread=if(has(22))silver else brass
        for(i in 0..3)block(-7+i*3,5-i*2,4,2,thread)
        block(-8,0,7,5,ink)
        block(-7,2,5,1,silver)
        block(-5,0,1,5,silver)
    }
    if(has(11) || has(24) || has(25)){
        block(1,-5,5,6,ink)
        block(2,-4,3,4,when{has(24)->silver;has(25)->brass;else->jewel})
    }
    if(busy)return false
    if(has(6)){
        block(-17,-4,12,16,ink)
        block(-16,-3,10,12,brass)
        block(-14,0,6,6,ash)
        block(-12,2,2,2,silver)
    }
    if(has(2) || has(23)){
        val limb=if(has(23))silver else brass
        block(13,-20,1,39,silver)
        for(i in 0..3){
            block(14+i*2,-20+i*4,3,5,limb)
            block(14+i*2,14-i*4,3,5,limb)
        }
        block(21,-5,3,9,ash)
        if(has(3)||has(4)||has(5)){
            block(11,-2,19,2,brass)
            block(11,-4,4,2,ash)
            block(11,0,4,2,ash)
            when {
                has(5) -> {
                    block(28,-5,3,8,silver)
                    block(31,-3,3,4,silver)
                    block(34,-2,2,2,silver)
                    block(15,-3,2,4,silver)
                }
                has(4) -> {
                    block(28,-4,4,6,jewel)
                    block(32,-2,2,2,jewel)
                    block(15,-3,2,4,jewel)
                }
                else -> block(29,-3,3,4,ash)
            }
        }
        return true
    }
    if(has(13)||has(14)){
        for(d in -1..1 step 2){
            if(d<0 && !has(14))continue
            block(14*d,-6,3,11,ash)
            block(14*d-4,-7,11,3,brass)
            val len=if(has(14))12 else 22
            block(14*d-1,-6-len,5,len,silver)
            block(14*d+2,-6-len,2,len,jewel)
            block(14*d,-8-len,3,2,silver)
        }
        return true
    }
    if(has(1)||has(15)||has(16)){
        block(14,-28,3,44,ash)
        block(14,-8,3,7,brass)
        if(has(16)){
            block(5,-28,21,12,ink)
            block(6,-27,19,8,brass)
            block(10,-27,11,8,ash)
        }else{
            block(11,-32,9,8,jewel)
            block(13,-36,5,9,silver)
            block(15,-40,2,7,silver)
            if(has(15)){
                block(18,-31,9,4,brass)
                block(24,-33,4,13,silver)
            }
        }
        return true
    }
    return false
}
