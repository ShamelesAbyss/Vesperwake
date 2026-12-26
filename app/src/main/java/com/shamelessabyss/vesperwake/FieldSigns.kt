// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** A scouting direction is a suggested search, never a predicted destination.
 * Remember only two public signs and a short strip of observed ground. */
internal class FieldSigns {
    companion object {
        const val NONE=Int.MIN_VALUE
        // Existing classified field bytes. Natural Stone + stone tile,
        // natural Sand + earth tile. Journal tiles have no source tag.
        private const val STONE=(4 shl 3) or 3
        private const val SAND=(7 shl 3) or 2
    }
    private val columns=IntArray(16){ NONE }
    private val faces=IntArray(16)
    private var row=NONE
    private var direction=0
    private var pairedBank=NONE
    private var pairedRoad=NONE
    private var vane=NONE
    private var shaft=NONE

    fun clear() {
        columns.fill(NONE)
        row=NONE
        direction=0
        pairedBank=NONE
        pairedRoad=NONE
        vane=NONE
        shaft=NONE
    }

    fun survey(x:Int,next:SiteSurvey) {
        if(direction==0) direction=if(x<0)-1 else 1
        val coasts=next.mask and 0x30
        for(site in next.places) when(site.code) {
            '4' -> pairedBank=site.x
            '9' -> pairedRoad=site.x
            '5','6' -> if(coasts!=0x30 || site===next.current) {
                // The dawn and drowned coasts can exchange sides by seed.
                direction=if(site.x<0)1 else -1
            }
        }
    }

    fun lowVane(x:Int,dx:Int) {
        if(dx in -12..12) vane=x+dx
    }

    /** Called only after the map's light and line-of-sight tests. The
     * player can read a level flint band from either side, across several
     * frames. A gap, an edit or a change of elevation breaks the pattern. */
    fun face(x:Int,y:Int,tag:Int) {
        if(shaft!=NONE) return
        if(row!=y) {
            columns.fill(NONE)
            row=y
        }
        val index=x and 15
        if(columns[index]==x && faces[index]==tag) return
        columns[index]=x
        faces[index]=tag
        if(tag!=STONE && tag!=SAND) return
        scan@ for(start in x-8..x) {
            for(i in 0..8) {
                val col=start+i
                val at=col and 15
                val material=if(i==0 || i==8) SAND else STONE
                if(columns[at]!=col || faces[at]!=material) continue@scan
            }
            shaft=start+4
            return
        }
    }

    private fun edge(lead:SiteClue)=when(lead) {
        SiteClue.MARSH -> pairedRoad
        SiteClue.GLASS -> pairedBank
        else -> NONE
    }

    fun label(lead:SiteClue,x:Int):String {
        if(lead==SiteClue.VAULT && shaft!=NONE)
            return when { x<shaft -> "Flint E"; x>shaft -> "Flint W"; else -> "Dig down" }
        if(lead==SiteClue.WIND && vane!=NONE)
            return when { x<vane -> "Vane E"; x>vane -> "Vane W"; else -> "Vane HERE" }
        val edge=edge(lead)
        if(edge!=NONE) {
            if(x<edge-16) return "Verge E"
            if(x>edge+16) return "Verge W"
            return if(lead==SiteClue.MARSH) {
                if(x<edge-4) "Pool near" else "Pool W"
            } else {
                if(x>edge+4) "Glass near" else "Glass E"
            }
        }
        return if(direction<0) "Scout W" else "Scout E"
    }

    fun advice(lead:SiteClue,x:Int):String {
        if(lead==SiteClue.VAULT && shaft!=NONE) return when {
            x==shaft -> "The middle of the flint band is here. Leave a way back up. "
            x<shaft -> "The flint band you crossed is east. "
            else -> "The flint band you crossed is west. "
        }
        if(lead==SiteClue.WIND && vane!=NONE) return when {
            x==vane -> "Stand on the lower bell. "
            x<vane -> "The bell you spotted is east. "
            else -> "The bell you spotted is west. "
        }
        val edge=edge(lead)
        if(edge!=NONE) {
            val landmark=if(lead==SiteClue.MARSH)"the glass road" else "the fishing pool"
            return when {
                x<edge-16 -> "Return east to $landmark. "
                x>edge+16 -> "Return west to $landmark. "
                else -> "You are near $landmark. "
            }
        }
        val side=if(direction<0)"west" else "east"
        return "Scout $side on the surface. At the shore turn back across the continent. "
    }
}
