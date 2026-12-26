// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** One published shrine, drawn behind actors. The site, support row and state
 * belong to Rust. No tile reads, animation clock, collision or discovery here. */
internal class Wayfire(val x:Int,val floor:Int,val kind:Int,val stage:Int) {
    companion object {
        const val LIMIT=120
        const val SIMPLE=24
        private const val INK=0xff211a33.toInt()
        private const val SHADOW=0xff383050.toInt()
        private const val SLATE=0xff565075.toInt()
        private const val DAWN=0xff93809d.toInt()
        private const val CUT=0xffcfacaf.toInt()
        private const val WOOD=0xff592f40.toInt()
        private const val RUST=0xffa55a4b.toInt()
        private const val BRASS=0xffdb8956.toInt()
        private const val GOLD=0xffffc477.toInt()
        private const val CREAM=0xfffff0ba.toInt()
        private const val REEF=0xff20475c.toInt()
        private const val TIDE=0xff27747c.toInt()
        private const val PATINA=0xff59aea1.toInt()
        private const val JADE=0xff9ce6c7.toInt()
        private const val RUBY=0xffb63256.toInt()
        private const val ROSE=0xffff6c63.toInt()
    }

    fun draw(b:LumenQuadBatch,cx:Double,cy:Double,mx:Float,my:Float,u:Float,tick:Long,animate:Boolean) {
        if(kind !in 0..2 || stage !in 0..2 || !cx.isFinite() || !cy.isFinite() ||
            !mx.isFinite() || !my.isFinite() || mx<=0f || my<=0f || !u.isFinite() ||
            u<1f || u>4096f || !b.canFitScene(SIMPLE))return
        val ox=mx+(x+.5-cx).toFloat()*u
        val oy=my+(floor-cy).toFloat()*u
        if(ox+2.2f*u<=0f || ox-2.2f*u>=2*mx || oy<=0f || oy-5*u>=2*my)return
        val p=u/16f
        // Position from a common baseline, positive heights above the floor.
        // All layers leave the central 20 x 26 texels free for the hero.
        fun stone(l:Int,z:Int,w:Int,h:Int,top:Int,bottom:Int=top,fx:Int=0) {
            b.gradient(ox+l*p,oy-(z+h)*p,ox+(l+w)*p,oy-z*p,top,bottom,fx)
        }
        val phase=if(animate)((tick/7+x*3L+floor) and 15L).toInt() else 0
        val drift=when(phase) { in 2..5 -> 1; in 10..13 -> -1; else -> 0 }
        val lit=stage==2
        val alarm=stage==1
        val facing=if(lit)GOLD else if(alarm)ROSE else PATINA
        val trim=if(lit)BRASS else if(alarm)RUBY else TIDE
        val bowl=when(kind) { 0->32; 1->31; else->55 }
        val full=u>=10f && b.canFitScene(LIMIT)

        // Keep the portal and signal even if effects or patrols have already
        // used most of the scene allowance. Neither path borrows the HUD.
        if(!full) {
            for(i in 0..1) {
                val l=if(i==0)-21 else 13
                stone(l,0,8,if(kind==2)50 else 47,if(kind==1)RUST else SLATE,INK)
                stone(l+1,1,2,39,if(kind==1)BRASS else DAWN,SHADOW)
                stone(l-2,0,12,5,trim,INK)
                stone(l-1,33,10,3,facing,WOOD)
            }
            when(kind) {
                0 -> {
                    stone(-26,44,52,7,DAWN,SHADOW)
                    stone(-8,50,16,9,SLATE,INK)
                    stone(-21,51,7,12,DAWN,SLATE)
                    stone(14,51,7,17,DAWN,SLATE)
                    stone(-4,57,8,5,facing,trim)
                    stone(-2,62,4,3,facing)
                }
                1 -> {
                    stone(-32,44,64,4,PATINA,INK)
                    for(i in 0..3)stone(-22+5*i,48+i*4,44-10*i,4,PATINA,REEF)
                    stone(-1,64,2,12,WOOD)
                    stone(1,70+drift,12,5,PATINA,TIDE)
                    stone(-31,48,6,4,GOLD,TIDE)
                    stone(25,48,6,4,GOLD,TIDE)
                }
                else -> {
                    stone(-23,44,46,6,RUST,INK)
                    stone(-14,50,28,4,BRASS,WOOD)
                    stone(-12,37,24,7,RUST,SHADOW)
                    stone(-8,32,16,5,WOOD,INK)
                    stone(-2,29,4,8,facing,trim)
                    stone(-21,50,3,10,GOLD,WOOD)
                    stone(17,48,2,18,WOOD)
                    stone(19,56+drift,14,8,RUBY,WOOD)
                }
            }
            if(kind!=2) {
                stone(-6,bowl,1,45-bowl,INK)
                stone(5,bowl,1,45-bowl,INK)
            }
            stone(-8,bowl-3,16,4,BRASS,INK)
            stone(-5,bowl+1,10,if(lit)10 else 5,facing,trim)
            if(lit)stone(-2+drift,bowl+9,4,if(kind==2)8 else 3,GOLD,ROSE)
            stone(-2,bowl+1,4,if(lit)7 else 4,if(alarm)INK else CREAM)
            return
        }

        // Each support sits on one neighbouring tile. Broken stone faces,
        // tide poles and fire-brick buttresses share only the footing.
        for(i in 0..1) {
            fun flank(l:Int,z:Int,w:Int,h:Int,top:Int,bottom:Int=top) {
                stone(if(i==0)-l-w else l,z,w,h,top,bottom)
            }
            flank(11,0,13,3,SLATE,INK)
            flank(13,3,9,3,DAWN,SHADOW)
            flank(12,2,7,1,if(i==0)CUT else DAWN)
            when(kind) {
                0 -> {
                    // Split basalt fins, chipped shoulders and inset jade reeds.
                    flank(12,5,10,35,INK)
                    flank(13,6,8,34,SLATE,SHADOW)
                    flank(12,13,2,19,DAWN,SLATE)
                    flank(14,31,6,11,DAWN,SLATE)
                    flank(17,30,4,2,SHADOW)
                    flank(15,28,3,2,INK)
                    flank(15,11,4,15,INK)
                    flank(16,14,1,11,facing,trim)
                    flank(17,18,2,2,facing)
                    flank(17,20,1,2,trim)
                    flank(12,8,10,2,RUST,WOOD)
                    flank(13,9,5,1,GOLD)
                    flank(10,37,14,6,INK)
                    flank(11,39,12,3,BRASS,WOOD)
                    val peak=62+i*6
                    flank(13,42,9,peak-42,DAWN,SLATE)
                    flank(15,peak,6,3,CUT,DAWN)
                    flank(20,53,2,peak-53,SHADOW)
                    flank(17,peak+3,4,3,DAWN,SLATE)
                    flank(20,peak+3,1,4,CUT)
                    flank(15,55,3,peak-57,SHADOW)
                    flank(16,56,1,peak-59,facing,trim)
                    flank(8,39,4,4,SLATE,INK)
                    flank(14,16,1,3,SLATE)
                    flank(14,21,1,4,DAWN)
                    flank(19,4,4,3,TIDE,REEF)
                    flank(22,6,1,3+i,JADE)
                    flank(12,0,3,2,PATINA)
                }
                1 -> {
                    // Salt-washed piles, brass whipping, pierced fence and struts.
                    flank(14,4,6,40,INK)
                    flank(15,4,3,39,RUST,WOOD)
                    flank(15,13,1,13,BRASS,RUST)
                    flank(13,5,8,5,REEF)
                    flank(14,8,6,2,PATINA,TIDE)
                    flank(13,28,8,4,WOOD)
                    flank(14,30,6,1,GOLD)
                    flank(13,27,7,1,BRASS)
                    for(j in 0..3)flank(18+j*2,31+j*2,4,4,RUST,WOOD)
                    flank(23,41,2,12,WOOD)
                    flank(23,52,2,2,BRASS)
                    flank(11,45,1,6,BRASS)
                    flank(17,44,2,7,WOOD)
                    // Pendants and a slender wind chime below the eaves.
                    val tail=if(i==0)1 else -drift
                    flank(28,32+tail,1,10-tail,BRASS)
                    flank(26,30+tail,5,3,INK)
                    flank(27,30+tail,3,2,facing)
                    flank(28,28+tail,1,2,trim)
                    flank(27,27+tail,3,1,GOLD)
                    flank(20,3,2,4,JADE,TIDE)
                    flank(22,5,1,6,PATINA)
                    flank(12,32,3,4,WOOD)
                    flank(10,36,4,4,RUST,WOOD)
                    flank(10,39,3,1,BRASS)
                    flank(24,34,1,8,PATINA,REEF)
                }
                2 -> {
                    // Staggered lava-brick pylons taper to a copper fire basket.
                    flank(11,3,12,12,INK)
                    flank(12,4,10,10,SLATE,SHADOW)
                    flank(12,14,10,14,INK)
                    flank(13,15,8,13,RUST,SHADOW)
                    flank(10,27,8,16,INK)
                    flank(11,28,6,15,SLATE,SHADOW)
                    flank(10,12,13,3,BRASS,WOOD)
                    flank(12,26,10,3,DAWN,SHADOW)
                    flank(12,27,5,1,BRASS)
                    flank(10,36,7,2,RUST,WOOD)
                    flank(10,37,4,1,GOLD)
                    flank(12,5,2,6,DAWN)
                    flank(14,17,2,7,BRASS,RUST)
                    flank(12,30,2,5,facing,trim)
                    flank(18,6,3,2,INK)
                    flank(16,8,3,1,SHADOW)
                    flank(18,22,3,2,WOOD)
                    flank(11,39,11,4,WOOD)
                    flank(8,41,13,4,RUST,INK)
                    flank(8,44,12,1,BRASS)
                    flank(18,42,3,10,INK)
                    flank(18,49,3,3,BRASS)
                    flank(13,18,4,1,WOOD)
                    flank(16,12,2,2,GOLD)
                    flank(11,25,4,2,WOOD)
                    flank(17,27,2,1,CUT)
                    // Corbelled steps carry the heavy beacon over the stone.
                    for(j in 0..2) {
                        flank(8-3*j,30+3*j,5,4,SHADOW,INK)
                        flank(8-3*j,33+3*j,3,1,BRASS)
                    }
                }
            }
        }

        when(kind) {
            0 -> {
                stone(-25,42,50,8,INK)
                stone(-26,47,52,4,DAWN,SLATE)
                stone(-22,50,43,2,CUT,DAWN)
                stone(-23,44,46,2,RUST,WOOD)
                stone(-21,45,41,1,GOLD)
                stone(-13,47,8,1,SHADOW)
                stone(14,49,5,2,SLATE)
                // Crescent cut all the way through the crown to the actual sky.
                stone(-11,47,22,6,SHADOW)
                stone(-8,51,16,4,SLATE)
                stone(-6,54,12,2,BRASS)
                for(i in 0..1) {
                    val l=if(i==0)-11 else 6
                    stone(l,53,5,8,DAWN,SLATE)
                    stone(if(i==0)-10 else 8,58,2,6,CUT,DAWN)
                    stone(if(i==0)-7 else 6,56,1,4,GOLD)
                    stone(if(i==0)-9 else 5,49,4,2,trim)
                }
                stone(-1,58,2,10,facing)
                stone(-3,60,6,5,trim)
                stone(-2,60,4,5,facing)
                stone(-1,61,2,3,CREAM)
                stone(-1,69+drift,2,2,GOLD)
                stone(-24,49,7,3,TIDE,REEF)
                stone(-23,45,2,6,PATINA,REEF)
                stone(-21,51,3,2,JADE)
                stone(21,48,4,3,PATINA,TIDE)
                stone(-25,39,2,9,TIDE,REEF)
                stone(-26,36,2,5,PATINA,REEF)
                stone(-25,34,1,4,JADE,TIDE)
                stone(-23,42,2,2,JADE)
                stone(21,46,1,5,JADE,TIDE)
                stone(-19,12,2,2,SLATE)
                stone(-20,13,1,2,DAWN)
            }
            1 -> {
                // A boat inverted into an awning with swept tips and a mast.
                stone(-30,40,60,5,INK)
                stone(-32,43,64,3,RUST,WOOD)
                stone(-31,45,62,1,GOLD)
                stone(-25,50,50,2,WOOD)
                stone(-24,51,48,1,BRASS)
                stone(-26,52,52,4,INK)
                for(i in 0..3) {
                    val w=26-i*6
                    stone(-w,55+i*3,w*2,4,TIDE,REEF)
                    stone(-w,58+i*3,w*2,1,if(i%2==0)PATINA else JADE)
                }
                for(i in 0..1) {
                    stone(if(i==0)-31 else 25,54,6,3,REEF)
                    stone(if(i==0)-32 else 28,56,4,3,PATINA,TIDE)
                    stone(if(i==0)-33 else 31,59,2,3,GOLD)
                }
                stone(-5,66,10,3,BRASS,WOOD)
                stone(-1,68,2,9,WOOD)
                stone(-1,76,2,2,GOLD)
                stone(1,71,6,4,JADE,TIDE)
                stone(7,70+drift,5,4,PATINA,REEF)
                stone(12,71+drift,3,2,JADE)
                stone(-4,45,8,7,WOOD)
                stone(-2,46,4,5,facing,trim)
                stone(-24,52,16,1,BRASS)
                stone(6,52,18,1,BRASS)
                stone(-3,59,6,3,REEF)
                stone(-1,56,2,9,GOLD,RUST)
                stone(-2,59,4,2,CREAM)
            }
            2 -> {
                stone(-21,42,42,5,INK)
                stone(-17,45,34,3,BRASS,WOOD)
                stone(-18,47,36,1,GOLD)
                stone(-12,47,24,4,RUST,WOOD)
                stone(-9,50,18,4,BRASS,WOOD)
                stone(-5,41,10,6,INK)
                stone(-3,38,6,6,WOOD)
                stone(-1,39,2,7,facing,trim)
                // A long, torn signal pennant on the windward mast.
                stone(18,47,2,23,WOOD)
                stone(18,58,1,10,BRASS)
                stone(17,68,4,3,GOLD,RUST)
                stone(20,56,5,11,RUBY,WOOD)
                stone(25,55+drift,5,11,ROSE,RUBY)
                stone(30,60+drift,4,5,RUBY)
                stone(30,55+drift,3,3,ROSE,RUBY)
                stone(21,61,6,1,GOLD)
                stone(22,59,2,5,CREAM)
                stone(-21,47,3,10,BRASS,WOOD)
                stone(-22,56,5,2,GOLD,RUST)
                stone(-20,58,1,5,GOLD)
                stone(-21,60,3,1,facing)
                stone(-12,52,4,5,RUST,WOOD)
                stone(8,52,4,5,RUST,WOOD)
                stone(-12,56,2,4,GOLD,BRASS)
                stone(10,56,2,4,GOLD,BRASS)
                stone(-6,41,12,1,BRASS)
                stone(-1,36,2,4,GOLD,trim)
            }
        }

        if(kind!=2) {
            val z=if(kind==0)42 else 40
            for(i in 0..1) {
                val l=if(i==0)-7 else 6
                stone(l,bowl,1,z-bowl,BRASS,WOOD)
                stone(l-1,z-2,3,2,GOLD,RUST)
            }
        }
        stone(-6,bowl-4,12,3,WOOD,INK)
        stone(-3,bowl-5,6,2,BRASS,WOOD)
        stone(-9,bowl-2,18,3,INK)
        stone(-8,bowl-1,16,1,BRASS)
        stone(-5,bowl,10,1,facing)
        val glow=if(animate)LumenQuadBatch.FX_EMISSIVE_GLOW else 0
        when(stage) {
            0 -> {
                // An unkindled, faceted seed in the cold brazier.
                stone(-3,bowl+2,6,4,REEF,INK)
                stone(-2,bowl+1,4,6,PATINA,REEF)
                stone(-1,bowl+3,2,5,JADE,PATINA)
                stone(-1+drift,bowl+5,1,2,CREAM)
            }
            1 -> {
                // The watcher's eye never blinks away during a patrol.
                stone(-9,bowl+1,18,10,0x04ff535f,0x54ff4157)
                stone(-6,bowl+3,12,4,INK)
                stone(-4,bowl+2,8,6,RUBY,WOOD)
                stone(-5,bowl+4,10,2,ROSE)
                stone(-3,bowl+3,6,4,GOLD,ROSE,glow)
                stone(-1+drift,bowl+3,2,5,INK)
                stone(-1+drift,bowl+6,1,1,CREAM)
                stone(-5,bowl+7,2,2,ROSE)
                stone(3,bowl+7,2,2,ROSE)
            }
            else -> {
                // A flame in three temperatures. Only sparks and the tongue
                // move. The warm pool and its reflection remain at the wick.
                val h=if(kind==2)16 else 9
                stone(-11,bowl,22,h,0x02ff8838,0x24ff9042)
                stone(-8,bowl-1,16,h+2,0x03ffca52,0x41ff993e)
                stone(-6,bowl+1,12,3,ROSE,RUBY)
                stone(-4,bowl+1,8,h/2+1,0xffff7039.toInt(),GOLD)
                stone(-2+drift,bowl+h/2,5,h/2,ROSE,0xffff9b39.toInt())
                stone(1+drift,bowl+h-2,2,3,BRASS,ROSE)
                stone(-5,bowl+3,2,3+drift,GOLD,ROSE)
                stone(4,bowl+3,2,4-drift,ROSE,GOLD)
                stone(-3,bowl+1,6,4,GOLD,CREAM)
                stone(-1+drift,bowl+4,2,h-6,GOLD,CREAM)
                if(kind==2) {
                    stone(-7,bowl+4,3,6-drift,ROSE,GOLD)
                    stone(-6,bowl+9-drift,1,3,GOLD)
                    stone(3,bowl+5,3,5+drift,ROSE,GOLD)
                }
                stone(-1,bowl+1,2,4,CREAM,-1,glow)
                stone(-5,bowl-1,10,1,CREAM)
                for(i in 0..2) {
                    val hop=(phase+i*5) and 15
                    val rise=if(kind==2)hop else hop/2
                    stone(-5+i*5+drift,bowl+7+rise,1,1,if(hop<10)CREAM else GOLD)
                }
            }
        }
    }
}
