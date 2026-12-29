// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Two fine trails stamped on the Windlass prod for a confirmed Rainpin.
 * The trails never detach or predict a hit. LEV1 owns the flying bolts. */
internal object RainpinArt {
    const val LIMIT=64

    fun draw(b:LumenQuadBatch,pose:TrailPose,tilt:Int,remaining:Int,side:Int,
             x:Float,y:Float,u:Float,left:Boolean,reduced:Boolean):Boolean {
        if(side!=(if(left)-1 else 1) || tilt !in 0..1 || remaining !in 1..18 ||
            !(pose.archery || pose.gait || pose.arcfall) || !b.artReady || !b.canFitScene(LIMIT) ||
            x !in -65536f..65536f || y !in -65536f..65536f || u !in 1f..2048f)return false
        val age=if(reduced)0 else 18-remaining
        val fade=if(reduced)202 else minOf(255,remaining*19)
        val q=u/32f
        val grip=11+pose.bowHandX(tilt)
        // The sixth segment of FletchingArt.windlass ends at local x=15.
        // During the two recoil cels the rigid stock moves a pixel inwards.
        val nose=if(age in 3..8)14 else 15
        val rail=if(tilt==0)-3 else -1
        fun ink(rgb:Int,a:Int=255)=rgb or ((a*fade/255) shl 24)
        // Use the same 13:9 projection as the stock, including the stepped
        // brackets at the far end. Mirror whole rectangles about the Hero.
        fun cut(at:Int,h:Int,w:Int,height:Int,top:Int,base:Int=top) {
            val a=nose+at
            val row=rail+h
            val dx=if(tilt==0)a else Math.floorDiv(13*a-9*row+8,16)
            val dy=if(tilt==0)row else Math.floorDiv(9*a+13*row+8,16)
            val l=grip+dx-w/2
            val t=pose.handY+dy-height/2
            val start=if(left)-l-w else l
            b.gradient(x+start*q,y+t*q,x+(start+w)*q,y+(t+height)*q,top,base)
        }
        val pearl=ink(0xffffe4)
        val span=if(reduced)9 else 10+minOf(12,3*age)+age/3
        for(s in -1..1 step 2) {
            val base=if(s<0)0xff9947 else 0x52bddb
            val tip=if(s<0)0xffdb79 else 0x9affdf
            val bright=ink(tip)
            val lane=2*s
            val parts=if(reduced)4 else 9
            // The raised edges of the two streaks meet at the socket and
            // separate by a hair at full extension, like a split feather.
            for(i in 0 until parts) {
                val start=1+(span-1)*i/parts
                val end=1+(span-1)*(i+1)/parts
                val mid=(start+end)/2
                val edge=if(i<parts-2 || span<21)lane else lane+s
                val wide=end-start+1
                cut(mid,edge,wide+2,4,ink(base,53),ink(tip,31))
                cut(mid,edge,wide,if(tilt==0 && i>0)1 else 2,
                    if(i==0 || i==parts-2)pearl else bright,ink(base))
            }
            cut(span,lane,2,2,pearl)
            cut(0,lane,2,3,bright,pearl)
            if(reduced)continue
            // A curved pair of gold and sea-glass vanes pulls back from
            // the prod. Flecks fall away as the light returns to the rail.
            val feather=5+age/2
            for(i in 0..3) {
                val along=5-i*2+age/3
                val out=s*(feather+i)
                cut(along,out,3,2,ink(base,97))
                cut(along+1,out,2,1,if(i==0)pearl else bright)
            }
            val spark=span-2
            val out=s*(5+age/3)
            cut(spark,out,3,1,bright)
            cut(spark,out,1,3,pearl)
            cut(spark-6,out+s*3,1,2,bright)
            cut(spark-11,out+s*2,1,1,pearl)
        }
        return true
    }
}
