// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** One observed opportunity after a reversal lands. No client countdown,
 * hit test, lock adjustment or retained reference to the JNI scratch array. */
internal class EmberWindow private constructor(
    val boss:Int,val skill:Int,val revision:Int,val stage:Int,
    val remaining:Int,val span:Int,val bonus:Int,val cue:Cue,
    private val x16:Int,private val y16:Int
) {
    enum class Cue(val label:String,val ink:Int) {
        TRACK("Track",0xffffd580.toInt()),
        MOVE("Reposition",0xffffb479.toInt()),
        STRIKE("Strike now",0xff8affe2.toInt()),
        PRECISE("Strike for crit",0xffffee93.toInt()),
        HIT("Hit",0xffffedb3.toInt())
    }
    val action get()=cue==Cue.STRIKE || cue==Cue.PRECISE
    val progress get()=remaining.toFloat()/span
    val name get()=motion[boss-1]
    fun instruction()=if(cue==Cue.HIT)bonus.toString()+" bonus damage" else cue.label

    companion object {
        const val PAGE=103
        const val QUADS=24
        private val motion=arrayOf("Reed flick","Bell pulse","Pearl sweep","Storm dive","Kiln heave",
            "Tide surge","Choir step","Honey arc","Star fall","Cinder rise")

        fun read(p:IntArray,w:IntArray):EmberWindow? {
            if(p.size!=28 || p[0]!=0x454d4231 || w.size!=28 || w[0]!=0x574c4431 ||
                p[1] !in 1..10 || p[1]!=w[11] || p[2]!=w[10] || w[14]!=3 || w[15]<=0 ||
                w[12] !in 1..w[4] || w[16]<=0 || p[3] !in 1..3 ||
                p[5] !in 1..36 || p[4] !in 1..p[5] || p[6]!=w[2] || p[7]!=w[3] ||
                p[8] !in 7..11 || p[11] !in 0..1 || p[12] !in 0..1 ||
                p[3]!=2 && p[12]!=0 ||
                (if(p[3]==3) p[10] !in 1..4095 else p[10]!=0))return null
            // A moving wound alone cannot light Use. Both the native open
            // bit and the current in-reach action must still be published.
            val cue=when {
                p[3]==3 -> Cue.HIT
                p[3]==1 || w[5] and 1==0 -> Cue.TRACK
                p[11]==0 || w[8]!=88 -> Cue.MOVE
                p[12]==1 -> Cue.PRECISE
                else -> Cue.STRIKE
            }
            return EmberWindow(p[1],p[8],p[2],p[3],p[4],p[5],p[10],cue,p[6],p[7])
        }
    }

    /** Four chipped corners around the actual strike point. They gather,
     * close and break outward on the published beats. Even at full closure
     * the gold aim square and split armour halves remain visible. */
    fun draw(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,animate:Boolean) {
        if(u<=0f || !u.isFinite() || !b.canFitScene(QUADS))return
        val x=mx+(x16/16.0-cx).toFloat()*u
        val y=my+(y16/16.0-cy).toFloat()*u
        if(!x.isFinite() || !y.isFinite())return
        val q=u/16f
        val fraction=if(animate)progress else .5f
        // The damage tab can begin 1.05 tiles to either side. Keep
        // the farthest spark under this boundary at every stage.
        val gap=when(stage) {
            1 -> 12f+2f*fraction
            2 -> 10f+2f*fraction
            else -> 10f+4f*(1f-fraction)
        }
        val tint=when(skill) {
            7->0xff89f4ab.toInt()
            8->0xffd0ebff.toInt()
            9->0xffffb157.toInt()
            10->0xff64c7ff.toInt()
            else->0xffff848a.toInt()
        }
        val rim=0xf1221635.toInt()
        val reach=if(action)5f else 3f
        for(sx in -1..1 step 2)for(sy in -1..1 step 2) {
            val px=x+sx*q*gap
            val py=y+sy*q*gap
            val ax=px-sx*q*reach*.5f
            val ay=py+sy*q*reach*.5f
            val r=q*(reach*.5f+1f)
            b.rect(ax-r,py-2*q,ax+r,py+2*q,rim)
            b.rect(px-2*q,ay-r,px+2*q,ay+r,rim)
            b.rect(ax-r+q,py-q,ax+r-q,py+q,cue.ink)
            b.rect(px-q,ay-r+q,px+q,ay+r-q,cue.ink)
            b.rect(px-q,py-q,px+q,py+q,0xfffff6de.toInt())
            val tx=px-sx*3*q
            val ty=py+sy*3*q
            b.rect(tx-q,ty-q,tx+q,ty+q,tint)
        }
    }
}
