// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** A brief cap of dew over a paid shoot. Only the accepted Grove action
 * starts it. Growth and the persistent deadline remain entirely in Rust. */
internal class GillPearls private constructor(
    private val x:Int,private val y:Int,private val species:Int,private val key:Int,
    private val session:Long,private val epoch:Long,private val start:Long
) {
    companion object {
        const val TICKS=54
        const val LIMIT=20

        // The growing shoot's Grove row carries no high bits. Recover its
        // spent bracket from exactly one matching resident RRT1 column.
        private fun shoot(trees:IntArray,x:Int,y:Int,species:Int):Int {
            if(trees.size !in 28..1792 || trees.size%28!=0)return 0
            var key=0
            for(i in trees.indices step 7) {
                if(trees[i]!=x || trees[i+1]!=y || trees[i+2]==0)continue
                if(key!=0 || trees[i+2]!=1 || trees[i+3]!=species || trees[i+4]!=0 ||
                    trees[i+5]!=1 && trees[i+5]!=-1)return 0
                key=trees[i+6]
                if(key ushr 16 !in 9..11)return 0 // spent, with habitat 1..3 only
            }
            return key
        }

        fun paid(panel:RootsPanel?,before:Int,after:Int,sid:Long,terrain:Long,tick:Long):GillPearls? {
            if(sid<=0 || tick<0 || before !in 1..8192 || panel==null ||
                Sporelight.tended(panel,before,after)==null)return null
            val p=panel.p
            if(p[15] !in -65536..65535 || p[16] !in -4096..4095 || p[18] !in 1..20 || p[19]!=0)return null
            val key=shoot(panel.forest,p[15],p[16],p[18])
            return if(key==0)null else GillPearls(p[15],p[16],p[18],key,sid,terrain,tick)
        }
    }

    fun matches(home:Velvetdeep,sid:Long,terrain:Long,tick:Long,forest:IntArray)=
        sid==session && terrain==epoch && tick>=start && tick-start<TICKS &&
            x==home.host+3*home.side && y==home.floor && home.zone==(key ushr 16 and 3) &&
            shoot(forest,x,y,species)==key

    fun draw(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,tick:Long,motion:Boolean) {
        // Leave the keeper and deferred grove pass their full budget.
        if(!b.artReady || !b.canFitScene(LIMIT+FungalClearing.LIMIT+1) || tick<start || tick-start>=TICKS ||
            u !in 1f..2048f || !mx.isFinite() || !my.isFinite() || mx<=0 || my<=0)return
        val root=mx+(x+.5-cx).toFloat()*u
        val floor=my+(y-cy).toFloat()*u
        if(!root.isFinite() || !floor.isFinite() || root+u<=0 || root-u>=2*mx ||
            floor<=0 || floor-1.6f*u>=2*my)return
        val age=(tick-start).toInt()
        val strength=if(motion)minOf(1f,(TICKS-age)/16f) else 1f
        val px=u/24f
        // The middle pearl rises first. The outer pair lingers at the
        // root, then spreads to form the keeper's curved hem in miniature.
        for(i in -2..2) {
            val d=abs(i)
            val t=if(motion)((age-d*3)/22f).coerceIn(0f,1f) else 1f
            val lift=t*(2f-t)
            val open=t*t*(3f-2f*t)
            val a=root+i*(3f+4f*open)*px
            val h=floor-(7f-d+(22f-d*d*1.75f)*lift)*px
            val radius=(7f-d)*px
            val r=(2.25f-d*.35f)*px
            val tint=if(d==1)0xbba7ff else 0x67ead9
            b.textured(a-radius,h-radius,a+radius,h+radius,1160f/512f,146f/512f,1192f/512f,178f/512f,
                ((201*strength).toInt() shl 24) or 0xffffff,LumenQuadBatch.TEX_SCENE)
            b.gradient(a-px*.5f,h,a+px*.5f,h+(4f+lift*(9f-d*3f))*px,
                ((182*strength).toInt() shl 24) or tint,tint)
            b.gradient(a-r,h-r,a+r,h+r,((255*strength).toInt() shl 24) or tint,
                ((225*strength).toInt() shl 24) or 0x615296)
            b.rect(a-r*.68f,h-r,a+r*.36f,h,((255*strength).toInt() shl 24) or 0xf1fffb)
        }
    }
}
