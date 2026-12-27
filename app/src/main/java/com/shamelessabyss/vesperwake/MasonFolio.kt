// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** The expedition owns discoveries. Plans are suggestions for ordinary,
 * paid ARC1 edits. Sharing a drawing cannot grant a pin or a refuge. */
internal class MasonPlan(val origin:NightHeading,val drawing:BuildPattern,private val hand:Int,
                         private val chapel:Boolean=false,private val pit:Boolean=false) {
    // The Honey stair belongs to the surface. The secondary drawing uses
    // WAY1's underground floor, never the height of the HZN1 pennant.
    fun lamps(window:BuildWindow):BuildPattern? {
        if(!chapel)return null
        val x=origin.x
        val y=origin.y
        if(window.existing(window.index(x,y),3) !in 3..4)return null
        for(dx in -2..2)for(up in 1..2){
            if(window.existing(window.index(x+dx,y-up),3)!=0)return null
        }
        val west=window.index(x-2,y-3)
        val east=window.index(x+2,y-3)
        for(i in intArrayOf(west,east))when(window.existing(i,4)){
            4 -> Unit // ARC1 conceals natural ore.
            0 -> if(window.status(i,4) !in listOf(0,2,3))return null
            else -> return null
        }
        return BuildPattern.capture("Twin lamps",5,1){ col,_->
            if((col==0 || col==4) && window.existing(west+col,4)==0)4 else 0
        }
    }

    /** Uprights go behind the walking lane. Only the weights are solid.
     * Never infer an earned post from a natural Stone facade. */
    fun hoist(window:BuildWindow):BuildPattern? {
        if(!pit)return null
        val x=origin.x
        val y=origin.y
        val cells=IntArray(15)
        for(col in intArrayOf(0,4)) {
            val post=x-2+col
            val base=window.index(post,y)
            if(window.existing(base,3) !in 3..4 || window.capture(post,y) and 255==4)return null
            for(row in 0..2) {
                val i=window.index(post,y-3+row)
                val layer=if(row==0)3 else 6
                val solid=window.existing(i,3)
                if(row!=0 && solid!=0)return null
                if(window.existing(i,layer)==layer) {
                    if(row==0 && (window.capture(post,y-3) and 255)!=3)return null
                    continue
                }
                if(solid!=0 || window.status(i,layer) !in listOf(0,2,3))return null
                cells[5*row+col]=layer
            }
        }
        return BuildPattern.capture("Pit hoist",5,3) { col,row -> cells[5*row+col] }
    }

    // A missing floor may be rebuilt one column at a time. FIT1 comes
    // from the same dry-bay and load-bearing checks as the Rust cabin.
    fun foundation(window:BuildWindow):BuildPattern? {
        if(hand==0)return null
        val holes=window.footing(origin.code-'1') ?: return null
        if(holes==0 || window.index(origin.x-1,origin.y)<0 || window.index(origin.x+1,origin.y)<0)return null
        return BuildPattern.capture("Stone footing",3,1) { x,_ ->
            if(holes and (1 shl x)!=0 && window.existing(window.index(origin.x-1+x,origin.y),3)==0)3 else 0
        }
    }
    private fun unstable(window:BuildWindow)=window.unstable(origin.code-'1')
    fun sideRoom(window:BuildWindow):BuildPattern? {
        if(origin.code !in "45" || !unstable(window) || anchor(window)==null)return null
        val beam=origin.x+2*hand
        if((1..2).any { window.existing(window.index(beam,origin.y-it),3)!=0 })return null
        if((1..2).all { window.existing(window.index(beam,origin.y-it),6)==6 })return null
        // Two added upper/lower panels extend the original roof one bay
        // toward the inland lamp. The doors remain passable.
        return BuildPattern.capture("Inland bay",5,2) { col,_ -> if(col==2+2*hand)6 else 0 }
    }
    fun guidance(window:BuildWindow):String? {
        if(pit) return if(hoist(window)!=null)
            "Pit hoist fits the missing back panels and stone weights. Preview the bill before Set."
            else "Keep the posts dry, with stone under each. A green cradle above the shaft marks the working hoist."
        if(chapel && window.index(origin.x,origin.y)>=0){
            return if(lamps(window)!=null)"Preview the empty brackets above the keepers with Twin lamps. Review the Lumen cost before Set."
            else "Leave two rows clear under the lamps. Rest between the keepers when both are lit and the chamber is quiet."
        }
        if(hand==0 || window.index(origin.x,origin.y)<0)return null
        return when {
            origin.code in "45" && unstable(window) -> {
                val direction=if(hand<0)"west" else "east"
                "Fit the shelter, then back the bay beneath its lamp. For Set home, stand one tile $direction of the mark. Replace loose sand under all three bays with stone, one tile at a time."
            }
            unstable(window) -> "Wet or loose bank. Align the shelter lamp here. Build on firmer ground for a registered home."
            foundation(window)!=null -> "Preview the missing floor stones first. Set them, then reopen Plans."
            anchor(window)!=null -> "Fit here lines up the lamp. Finish tall roofs from higher ground."
            else -> "Level three dry, solid tiles at the mark. Clear two rows above them and leave the lamp ring open."
        }
    }
    /** Fit the entire plan on its original bank. Clamping would light a false socket. */
    fun anchor(window:BuildWindow):Pair<Int,Int>? {
        val marsh=unstable(window)
        if(hand==0 || !marsh && window.footing(origin.code-'1')!=0)return null
        val x=origin.x
        val y=origin.y
        val left=x-drawing.width/2
        val up=y-drawing.height
        if(window.index(left,up)<0 || window.index(left+drawing.width-1,y-1)<0)return null
        // Avoid pitching a shelter over a cut floor, on a filled doorway,
        // or against an existing beam. Never generate demolition instructions.
        for(dx in -1..1) {
            if(!marsh && window.existing(window.index(x+dx,y),3) !in 1..3)return null
            for(dy in 1..2)if(window.existing(window.index(x+dx,y-dy),3)!=0)return null
        }
        val ring=window.index(x+hand*2,y-4)
        if(window.existing(ring,4) !in listOf(0,4))return null
        return x to y-1
    }
}

internal object MasonFolio {
    // A refuge drawing ends at the foot of the rear panels. Both doors
    // remain open. Orient its single Lumen shoulder from the HZN1 record.
    private val studies by lazy { listOf(
        planRows("Fir bough lodge",
            "...m...",
            "..mem..",
            ".lwewm.",
            ".eeeee.",
            "..www..",
            "..www.."),
        planRows("Honey stair",
            "....l....",
            "...sss...",
            "..sswss..",
            ".sswwwss.",
            "ss.....ss"),
        planRows("Sluice walk",
            "l.......l",
            "w..www..w",
            "sspppppss",
            ".s.....s.",
            ".s.....s."),
        planRows("Reed boathouse",
            "...mmm...",
            ".mmwwwmm.",
            "..lwww.w.",
            ".eeeeeee.",
            ".w.www.w.",
            ".w.www.w."),
        planRows("Snowglass cloister",
            ".s.....s.",
            ".s..m..s.",
            ".s.sms.s.",
            ".slwwwss.",
            "sssssssss",
            "...www...",
            "...www..."),
        planRows("Keel lantern",
            "..l..",
            ".www.",
            ".sss.",
            "..w..",
            "w.w.w",
            "sssss",
            ".s.s."),
        planRows("Bell keeper stair",
            "......l..",
            "......w..",
            "......sss",
            "....pp..w",
            "..pp....w",
            "pp......s"),
        planRows("Pithead hoist",
            "sssss..",
            "w.w.l..",
            "w.w....",
            "w.w..pp",
            "w.wpp..",
            "sss...."),
        planRows("Glass road inn",
            ".s.......s.",
            ".s.s...s.s.",
            ".ssls.ssss.",
            ".sssssssss.",
            "..wwwwwww..",
            "..w.www.w..")
    ) }
    fun recover(survey:SiteSurvey?,marks:List<HorizonMark>):List<MasonPlan> {
        if(survey==null || survey.mask !in 1..511)return emptyList()
        return survey.places.distinctBy { it.code }.mapNotNull { place ->
            val i=place.code-'1'
            if(i !in 0..8 || survey.mask and (1 shl i)==0 || !NightHeading.inBounds(place.x,place.y))
                return@mapNotNull null
            val hand=if(i==0 || i==3 || i==4 || i==8)marks.singleOrNull {
                it.slot==i && it.known && it.x==place.x && it.y==place.y
            }?.socket?.takeIf { it==-1 || it==1 } ?: 0 else 0
            val plan=studies[i]
            val chamber=i==1 && survey.current==place && marks.singleOrNull {
                it.slot==1 && it.known && it.x==place.x && it.y<place.y
            }!=null
            val pit=i==7 && survey.current==place && marks.singleOrNull {
                it.slot==7 && it.known && it.x==place.x && it.y<place.y
            }!=null
            MasonPlan(place,if(hand>0)plan.mirrored() else plan,hand,chamber,pit)
        }
    }
}
