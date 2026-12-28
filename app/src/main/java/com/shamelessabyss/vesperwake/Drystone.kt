// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Art for a single visible VLT1 anchor. The caller gates lighting and
 * publishes the Rust facts together. No geology or loot is inferred. */
internal class Drystone(val x:Int,val y:Int,val family:Int,val stage:Int,val depth:Int=0) {
    private class Masonry(val shadow:Int,val face:Int,val edge:Int,val inlay:Int,val spark:Int)
    companion object {
        const val LIMIT=64
        const val SIMPLE=18
        private const val INK=0xff171226.toInt()
        private const val CAVE=0xff2b223c.toInt()
        private const val BRONZE=0xff8d5042.toInt()
        private const val BRASS=0xffe49956.toInt()
        private const val GOLD=0xffffcf78.toInt()
        private const val DAWN=0xfffff2c5.toInt()
        private const val JADE=0xff83efbe.toInt()
        private const val ALERT=0xffff765d.toInt()
        private const val COLD=0xff99b8d9.toInt()
        private val stone=arrayOf(
            Masonry(0xff514559.toInt(),0xffa18d88.toInt(),0xffe3cec0.toInt(),
                0xff44b7a1.toInt(),0xffa4ffdc.toInt()), // chalk and flint
            Masonry(0xff5a2837.toInt(),0xffac503e.toInt(),0xffffa65e.toInt(),
                0xffed863a.toInt(),0xffffd773.toInt()), // copper in clay
            Masonry(0xff39385d.toInt(),0xff646a9c.toInt(),0xffa0c5e8.toInt(),
                0xffb576ef.toInt(),0xfff3c1ff.toInt())) // iron in crystal shale
    }

    fun draw(b:LumenQuadBatch,cx:Double,cy:Double,mx:Float,my:Float,u:Float,tick:Long,animate:Boolean) {
        if(depth !in 0..25 || depth>0 && stage!=1 || family !in 1..3 || stage !in 1..9 || !b.canFitScene(SIMPLE) ||
            u !in 1f..4096f || !cx.isFinite() || !cy.isFinite() ||
            !mx.isFinite() || !my.isFinite() || mx<=0 || my<=0)return
        val left=mx+(x-cx).toFloat()*u
        val floor=my+(y+(if(stage==1 || stage==9)0.0 else 1.0)-cy).toFloat()*u
        if(left+u<=0f || left>=2*mx || floor<=0f || floor-(if(stage<4)u else 2*u)>=2*my)return
        val p=u/16
        val cut=stone[family-1]
        val fine=u>=14f && b.canFitScene(LIMIT)
        val phase=if(animate)((tick/7).toInt() and 15) else 0
        val shine=if(animate && phase in 4..7)DAWN else cut.spark
        val glow=if(animate)LumenQuadBatch.FX_EMISSIVE_GLOW else 0
        // All coordinates are relative to the permitted lower-left corner.
        fun slab(l:Int,z:Int,w:Int,h:Int,top:Int,bottom:Int=top,fx:Int=0) {
            b.gradient(left+l*p,floor-(z+h)*p,left+(l+w)*p,floor-z*p,top,bottom,fx)
        }
        fun point(z:Int,color:Int) {
            slab(3,z+3,3,2,color)
            slab(10,z+3,3,2,color)
            slab(5,z+2,2,2,color)
            slab(9,z+2,2,2,color)
            slab(6,z+1,4,2,color)
            slab(7,z,2,1,color,color,glow)
        }

        if(stage==9) {
            // The deck owns the contact plane at y. Leave the middle ten
            // pixels clear to standing height, even on the last short rise.
            for(i in 0..1) {
                val post=13*i
                slab(post,0,3,24,cut.shadow,INK)
                slab(14*i,3,2,20,cut.edge,cut.shadow)
                slab(post,0,3,4,cut.face,INK)
                if(fine) {
                    val pin=post+1
                    slab(15*i,5,1,14,cut.shadow,INK)
                    slab(pin,5,1,16,cut.face,BRONZE)
                    slab(post,3,3,2,cut.edge,cut.shadow)
                    slab(pin,1,1,2,BRASS,BRONZE)
                    slab(post,18,3,4,INK)
                    slab(post,21,3,1,BRASS)
                    slab(post,18,3,1,cut.face)
                    slab(pin,19,1,2,cut.spark,cut.inlay)
                    slab(post,8,3,2,cut.shadow,INK)
                    slab(pin,9,1,1,GOLD)
                    val link=if(animate) (phase/2+i*4) and 7 else 3
                    slab(pin,10+link,1,1,cut.edge)
                }
            }
            when(family) {
                1 -> { // Flint. A stepped chalk gable shelters a sea-glass lantern.
                    for(i in 0..2) {
                        val z=23+2*i
                        slab(2*i,z,4,3,cut.edge,cut.shadow)
                        slab(12-2*i,z,4,3,cut.edge,cut.shadow)
                    }
                    slab(6,29,4,3,cut.edge,cut.shadow)
                    slab(6,23,4,6,INK)
                    slab(7,23,2,6,BRASS,BRONZE)
                    slab(6,24,4,3,shine,cut.inlay,glow)
                    slab(5,27,6,1,cut.edge,cut.shadow)
                    if(fine) {
                        for(i in 0..2) {
                            slab(2*i,25+2*i,3,1,cut.edge)
                            slab(13-2*i,25+2*i,3,1,cut.edge)
                        }
                        slab(7,30,2,2,cut.spark,cut.inlay)
                        slab(5,24,1,3,BRONZE,INK)
                        slab(10,24,1,3,BRONZE,INK)
                        slab(7,25,2,2,DAWN,shine)
                        slab(6,23,4,1,BRASS,BRONZE)
                    }
                }
                2 -> { // Copper. A flanged winding drum between two low stops.
                    slab(0,23,16,4,cut.shadow,INK)
                    slab(0,25,16,1,cut.edge,cut.face)
                    for(i in 0..1) {
                        slab(13*i,27,3,2,cut.edge,cut.shadow)
                        slab(1+12*i,23,2,2,GOLD,BRONZE)
                    }
                    slab(4,25,8,5,INK)
                    slab(6,23,4,9,INK)
                    slab(5,25,6,5,cut.edge,cut.shadow)
                    slab(6,24,4,7,cut.edge,cut.face)
                    slab(6,26,4,3,CAVE)
                    slab(7,26,2,3,shine,cut.inlay,glow)
                    if(fine) {
                        for(i in 0..1) {
                            slab(13*i,26,3,1,cut.face)
                            slab(1+13*i,27,1,1,DAWN)
                            slab(2+9*i,25,3,1,BRASS)
                            slab(4+7*i,26,1,3,cut.face,BRONZE)
                            slab(5+5*i,25,1,5,cut.edge,BRONZE)
                            slab(7,24+i*6,2,1,GOLD,BRONZE)
                        }
                        slab(6,30,4,1,cut.edge)
                        slab(7,27,2,1,DAWN)
                        val tooth=if(animate) phase/4 else 1
                        slab(6+tooth,30,1,1,DAWN)
                    }
                }
                else -> { // Iron. Twin amethyst pinnacles and a suspended keel.
                    slab(0,26,16,2,cut.edge,cut.shadow)
                    slab(4,25,8,2,cut.face,cut.shadow)
                    slab(6,24,4,3,shine,cut.inlay,glow)
                    slab(7,23,2,2,cut.inlay,cut.shadow)
                    for(i in 0..1) {
                        val l=12*i
                        slab(l,23,4,7,cut.edge,cut.shadow)
                        slab(l+1,29,2,3,cut.spark,cut.inlay)
                        slab(l,23,4,2,BRASS,BRONZE)
                        slab(l+1,25,2,4,cut.shadow,INK)
                        if(fine) {
                            slab(l,28,4,1,cut.edge)
                            slab(l+1,25,2,2,cut.inlay,cut.shadow)
                            slab(l+1+i,30,1,2,DAWN,cut.spark)
                            slab(l+1,24,2,1,GOLD)
                            slab(4+i*6,24,2,1,cut.face,cut.shadow)
                        }
                    }
                    if(fine) {
                        slab(7,25,2,2,DAWN,shine)
                        slab(6,27,4,1,BRASS)
                        slab(7,28,2,1,cut.edge,cut.face)
                    }
                }
            }
            return
        }
        if(stage==1 && depth>0) {
            // A single lit, excavated cell. Its openwork shows how the
            // crew carried light. The point always marks the next cut.
            val tier=if(depth>=9)2 else if(depth>=4)1 else 0
            slab(2,0,12,2,cut.shadow,INK)
            slab(1,2,14,1,cut.edge,cut.face)
            slab(3,3,10,5,INK)
            slab(6,7,4,8,INK)
            slab(7,7,2,8,BRASS,BRONZE)
            slab(5,14,6,2,cut.edge,cut.shadow)
            slab(7,14,2,1,shine,cut.inlay,glow)
            if(fine) {
                // Brass depth notches advance down the left rail. The
                // carved rim opens once at four cuts and again at nine.
                for(i in 0 until minOf(5,(depth-1)%5+1))slab(0,4+2*i,1,1,cut.spark)
                for(i in 0 until (depth-1)/5)slab(15,4+2*i,1,1,GOLD)
                for(side in 0..1) {
                    val a=if(side==0)1 else 13
                    slab(a,3,2,2,cut.face,cut.shadow)
                    if(tier>=1) {
                        slab(a,5,2,2,cut.edge,cut.face)
                        slab(a,7,1,1,cut.inlay)
                    }
                    if(tier==2) {
                        slab(a,12,2,1,BRASS)
                        slab(a+side,13,1,2,shine,cut.inlay,glow)
                    }
                }
            }
            when(family) {
                1 -> { // A flint striker and two green sparks.
                    slab(3,8,5,3,cut.edge,cut.face)
                    slab(8,8,5,3,cut.face,cut.shadow)
                    slab(7,10,2,3,shine,cut.inlay,glow)
                    if(fine) {
                        slab(3,9,3,2,cut.shadow,INK)
                        slab(10,9,3,2,cut.edge,cut.face)
                        slab(6,10,4,1,DAWN,cut.spark)
                        slab(7,11,1,1,DAWN)
                        if(tier>0) {
                            val lift=if(animate)phase/5 else 1
                            slab(5,11+lift,1,1,shine)
                            slab(10,14-lift,1,1,cut.spark)
                        }
                        if(tier==2) {
                            slab(3,11,1,2,cut.inlay)
                            slab(12,11,1,2,cut.inlay)
                        }
                    }
                }
                2 -> { // A copper basin hung beneath a trickling spout.
                    slab(4,7,8,3,cut.edge,cut.shadow)
                    slab(2,9,12,2,BRASS,cut.face)
                    slab(4,10,8,1,shine,cut.inlay,glow)
                    if(fine) {
                        slab(5,7,6,2,cut.face,BRONZE)
                        slab(6,7,4,2,GOLD,cut.face)
                        slab(7,11,2,3,INK)
                        slab(7,13-(if(animate)phase/6 else 1),2,1,COLD,DAWN,glow)
                        if(tier>=1) {
                            slab(3,11,2,1,cut.edge)
                            slab(11,11,2,1,cut.edge)
                        }
                        if(tier==2) {
                            slab(4,12,1,2,cut.face)
                            slab(11,12,1,2,cut.face)
                            slab(5,10,2,1,DAWN)
                        }
                    }
                }
                else -> { // A three-pronged crystal signal.
                    slab(3,7,3,5,cut.edge,cut.face)
                    slab(10,7,3,5,cut.edge,cut.face)
                    slab(7,8,2,6,shine,cut.inlay,glow)
                    if(fine) {
                        slab(4,8,1,5,cut.spark,cut.inlay)
                        slab(11,8,1,5,cut.inlay,cut.shadow)
                        slab(6,9,4,3,cut.inlay,cut.shadow)
                        slab(7,10,2,2,DAWN,cut.spark)
                        if(tier>0)for(side in 0..1)slab(3+side*9,12,1,2,cut.spark,cut.inlay)
                        if(tier==2)for(i in 0..2) {
                            val pulse=if(!animate || phase/5==i)DAWN else cut.inlay
                            slab(3+4*i,13,2,1,pulse,cut.spark,glow)
                        }
                    }
                }
            }
            point(3,shine)
            return
        }
        if(stage==1) {
            // One tile of air over the marked floor. The split arrow stays
            // visible even when the animation and the glints are disabled.
            slab(0,0,16,3,cut.shadow,INK)
            slab(1,2,14,5,INK)
            slab(2,7,12,4,INK)
            slab(4,11,8,2,INK)
            slab(5,13,6,2,cut.edge,cut.face)
            slab(1,2,14,1,cut.edge)
            if(fine) {
                for(i in 0..2) {
                    slab(1+5*i,0,4,2,cut.face,cut.shadow)
                    slab(2+5*i,2,2,1,cut.edge)
                }
                when(family) {
                    1 -> {
                        slab(0,3,3,3,cut.edge,cut.face)
                        slab(1,6,3,3,cut.face,cut.shadow)
                        slab(2,9,4,2,cut.edge,cut.face)
                        slab(10,9,4,2,cut.face,cut.shadow)
                        slab(13,3,2,5,cut.edge,cut.face)
                        slab(3,11,9,1,cut.edge)
                    }
                    2 -> {
                        for(i in 0..2) {
                            slab(i,3+i*3,2,3,cut.edge,cut.shadow)
                            slab(14-i,3+i*3,2,3,cut.edge,cut.shadow)
                        }
                        slab(4,12,8,1,BRASS)
                        slab(7,14,2,2,GOLD,BRASS)
                    }
                    else -> {
                        for(l in 1..13 step 12) {
                            slab(l,3,2,8,cut.face,cut.shadow)
                            slab(l,10,2,2,cut.edge,cut.face)
                            slab(l,12,1,2,cut.spark,cut.inlay)
                        }
                        slab(6,13,4,3,cut.spark,cut.face)
                        slab(4,11,8,1,cut.face)
                    }
                }
                slab(4,4,8,7,CAVE,INK)
            } else {
                slab(1,3,2,5,cut.face,cut.shadow)
                slab(13,3,2,5,cut.face,cut.shadow)
                slab(3,9,10,2,cut.edge,cut.shadow)
            }
            val drop=if(animate)phase/6 else 1
            slab(7,6,2,6,cut.inlay,cut.spark)
            slab(7,10-drop*2,2,2,shine,cut.inlay,glow)
            point(4,cut.spark)
            return
        }
        if(stage<=3) {
            // Copper cramps and cut bevels leave the real seal material
            // showing through. The second cut has only one intact binding.
            val split=stage==3
            slab(0,12,if(split)8 else 16,3,cut.edge,cut.shadow)
            slab(0,1,16,3,cut.face,cut.shadow)
            slab(0,4,3,8,cut.face,cut.shadow)
            slab(13,4,3,if(split)3 else 8,cut.face,cut.shadow)
            slab(3,4,10,8,0xea211831.toInt(),0xb0171129.toInt())
            if(fine) {
                for(i in 0..2) {
                    slab(1+5*i,1,4,1,cut.edge)
                    slab(5*i,0,1,3,INK)
                    if(i==0 || !split)slab(1+5*i,14,3,1,cut.spark,cut.edge)
                }
                slab(1,5,1,6,cut.edge,cut.face)
                slab(2,7,1,3,cut.shadow)
                slab(14,4,1,if(split)3 else 7,cut.face,cut.edge)
                slab(3,11,if(split)4 else 10,1,BRONZE)
                slab(3,4,10,1,BRASS,BRONZE)
                for(i in 0..(if(split)0 else 1)) {
                    val l=2+9*i
                    slab(l,12,3,4,INK)
                    slab(l+1,12,1,3,GOLD,BRONZE)
                    slab(l,13,3,1,BRASS)
                }
                if(split) {
                    slab(11,8,2,1,cut.edge,cut.shadow)
                    slab(9,13,1,1,cut.face)
                    slab(13,14,1,1,cut.spark)
                    slab(6,2,2,3,INK)
                    slab(5,1,2,2,cut.inlay)
                }
            }
            // Two intact seals, then one fractured arc and a bright seam.
            if(!split) {
                point(5,shine)
                slab(7,8,2,4,cut.inlay,shine)
            } else {
                slab(4,5,2,2,cut.inlay)
                slab(6,5,3,3,shine,cut.inlay)
                slab(7,7,3,2,cut.inlay)
                slab(9,9,2,2,shine)
                slab(10,11,2,2,cut.spark,cut.inlay,glow)
                slab(12,9,2,1,cut.spark)
                slab(11,13,1,2,shine)
            }
            if(fine)slab(4+phase/2,2,2,1,shine)
            return
        }

        // Open niche. Keep the middle band empty and the status crest
        // above a standing Surveyor. No claim state is inferred from time.
        val spent=stage==6
        val color=when(stage) {
            4 -> GOLD
            5 -> ALERT
            6 -> JADE
            7 -> cut.spark
            else -> COLD
        }
        slab(0,0,16,2,cut.edge,cut.shadow)
        slab(1,2,14,if(spent)5 else 8,INK)
        slab(2,3,12,if(spent)3 else 6,cut.face,cut.shadow)
        slab(2,6,12,1,if(spent)CAVE else GOLD)
        if(!spent)slab(7,4,2,4,color,BRONZE)
        if(fine) {
            for(i in 0..1) {
                val l=2+10*i
                slab(l,2,2,4,BRASS,BRONZE)
                slab(l,4,1,1,DAWN)
                slab(l,7,2,2,cut.edge,cut.face)
                slab(i*14,0,2,3,cut.face,cut.shadow)
            }
            slab(5,3,6,1,cut.face)
            if(spent) {
                slab(1,7,14,3,cut.face,cut.shadow)
                slab(2,7,12,2,CAVE,INK)
                slab(2,10,12,1,cut.edge)
                slab(3,5,10,2,INK)
                slab(3,5,10,1,BRONZE)
            } else {
                slab(2,9,12,1,cut.edge)
                slab(3,10,10,1,cut.face)
                slab(6,4,4,4,INK)
                slab(7,5,2,2,color,cut.inlay,glow)
                slab(8,6,1,1,DAWN)
            }
            val drift=if(phase in 5..11)1 else 0
            slab(0,20,16,11,0x04251c36,0x4f382449)
            for(i in 0..1) {
                val post=1+i*13
                slab(post,8,1,12,cut.shadow,BRONZE)
                slab(post,11,1,2,cut.edge,cut.face)
                slab(post,16,1,2,cut.edge,cut.face)
                slab(i*14,23,2,5,cut.edge,cut.face)
                slab(1+i*13,21,1,2,cut.shadow)
                slab(1+i*13,18+drift,1,2,if(spent)COLD else cut.spark)
                slab(1+i*12,28,2,2,cut.face)
            }
            if(stage==4 || spent)for(i in 0..1) {
                val offset=(phase+i*4) and 7
                slab(5+i*5,if(spent)18-offset else 11+offset,1,1,if(spent)COLD else GOLD)
            }
            slab(4,30,8,2,cut.edge,cut.shadow)
            slab(4,20,8,2,cut.shadow,cut.face)
            slab(7,19,2,2,color,cut.face)
            slab(7,31,2,1,shine)
        }
        slab(2,22,12,8,INK)
        slab(3,21,10,10,CAVE,INK)
        when(stage) {
            4 -> { // Faceted prize
                for(i in 0..3)slab(4+i,25-i,8-2*i,2+2*i,if(i<2)GOLD else DAWN,BRASS)
                slab(4,26,8,1,DAWN,GOLD,glow)
                slab(6+phase/5,27,1,2,DAWN)
            }
            5 -> { // Tied pack with a bright stop bar
                slab(4,23,8,4,BRASS,BRONZE)
                slab(5,22,6,6,BRASS,BRONZE)
                slab(5,29,2,1,ALERT)
                slab(9,29,2,1,ALERT)
                slab(6,28,4,1,GOLD)
                slab(4,24,8,2,ALERT)
                slab(5,25,6,1,if(phase<8)DAWN else GOLD)
            }
            6 -> { // Empty coffer with a settled check
                slab(4,25,2,2,JADE)
                slab(5,24,2,2,JADE)
                for(i in 0..4)slab(6+i,23+i,2,2,if(i==phase/3)DAWN else JADE)
            }
            7 -> { // Pick head and grip
                slab(5,27,5,2,cut.spark,cut.inlay)
                slab(9,26,2,2,cut.spark)
                slab(11,25,1,2,cut.edge)
                for(i in 0..3)slab(4+i,23+i,2,2,BRASS,BRONZE)
                slab(5+phase/4,28,1,1,DAWN)
            }
            8 -> { // Land on a firm floor
                slab(4,22,8,1,COLD)
                slab(5,23,6,1,cut.face)
                point(if(phase<8)25 else 24,COLD)
            }
        }
    }
}
