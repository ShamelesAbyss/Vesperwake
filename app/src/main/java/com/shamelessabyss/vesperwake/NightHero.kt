// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Authored combinations of existing v1 choices. No extra wardrobe tag,
 * slot, or world mutation. A look never changes the player's name or UUID. */
internal data class NightLook(val name:String,val values:List<Int>) {
    fun applyTo(hero:HeroIdentity)=hero.copy(look=values)

    companion object {
        val styles=listOf(
            NightLook("Fen keeper",listOf(2,0,1,1,0,1,1,1)),
            NightLook("Cloudpine scout",listOf(0,1,2,2,3,0,3,0)),
            NightLook("Steppe weaver",listOf(2,2,4,3,4,2,0,2)),
            NightLook("Sunscar smith",listOf(1,2,0,0,1,2,2,0)),
            NightLook("Tide catcher",listOf(1,1,3,3,2,0,1,2)),
            NightLook("Rimepeak guide",listOf(0,0,2,1,3,1,4,1))
        )
    }
}

/** A still UI portrait using the exact coordinates emitted to LUMEN by
 * RootsPanel.outfit. Leave the source hero sheet and neutral Surveyor intact. */
internal object NightPortrait {
    const val WIDTH=64
    const val HEIGHT=68
    const val X=26
    const val Y=42

    fun hand(worn:Int)=WornSlot.HAND.patterns.firstOrNull { worn.hasKit(it) } ?: 0
    fun emptyBow(worn:Int)=hand(worn) in kitBows &&
        WornSlot.AMMO.patterns.none { worn.hasKit(it) }
    fun description(worn:Int):String {
        val names=WornSlot.entries.mapNotNull { slot ->
            slot.patterns.firstOrNull { worn.hasKit(it) }?.let(::kitItemName)
        }
        val bow=if(emptyBow(worn)) " · No arrows loaded" else ""
        return names.joinToString(", ")+bow
    }

    fun compose(pixels:IntArray,worn:Int) {
        require(pixels.size==WIDTH*HEIGHT)
        kitBlocks(worn,false,true) { l,t,w,h,c ->
            for(j in Y+t until Y+t+h) for(i in X+l until X+l+w)
                pixels[j*WIDTH+i]=c
        }
        ArsenalArt.paintPortrait(pixels,worn)
    }
}
