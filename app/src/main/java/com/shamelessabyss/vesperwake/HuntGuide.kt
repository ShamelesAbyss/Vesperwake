// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.Tile

/** Field notes for the published WLD1 boss order. No station queries,
 * seed scans, simulated phases, edit commands or inferred discoveries. */
internal data class HuntRoute(
    val id:Int,val title:String,val habitat:String,val offering:String,val cost:List<Tile>,
    val route:String,val relic:String,val benefit:String,val salvage:String,
    val attacks:List<Int>,val finale:String,val advice:String,val site:Char?=null
)

internal data class ReturnArt(val name:String,val focus:Int,val effects:List<Int>,val tip:String)

internal object HuntNotes {
    private val stone=Tile.STONE
    private val moss=Tile.MOSS
    private val earth=Tile.EARTH
    private val light=Tile.LUMEN
    private const val CROSS_STEP = "\nRiver and newer worlds · Step clear left, right, left or the reverse without guarding. Return to center after each impact. If the fourth warning splits, stand in the one-tile gap at impact. Even an early step earns a perfect dodge. If blocked, defend as usual."
    val routes=listOf(
        HuntRoute(1,"Reed Regent","Lanternfen","Wick Crown",listOf(stone),
            "Find a dry, level stretch of the fen. On a River shore, look for five tiles of even ground. In older Deep Country worlds, stand on the aqueduct span.",
            "Marsh Seal","One extra hunt life. Unlocks riding and the Fen sickle recipe.","3 moss",
            listOf(1,2,10),"Briar Bloom","Snare pulls the mark toward the call site. Jump clear or deflect. Ground the Thorn Lash."+CROSS_STEP),
        HuntRoute(2,"Unstruck Bell","Hollow Deeps","Echo Chime",listOf(stone),
            "Dig down to Hollow Deeps. Wait for the floor to settle. Use Cut alcove to clear a space three tiles wide and two high above a solid floor.",
            "Bell Tongue","Longer lift, wider hollow detection and the Bell staff recipe.","3 copper ore",
            listOf(3,4,9),"Bell Rift","In phase two, chain two openings. A placed Lumen one or two tiles beside the core, with clear air between, also breaks the echo."),
        HuntRoute(3,"Pearl Widow","Auroral Sea","Pearl Veil",listOf(stone,moss),
            "Follow the Auroral coast. Stand on firm ground with water immediately above the floor. Keep a dry ledge close.",
            "Tide Silk","Protects against Undertow.","1 moss and 2 Lumen",
            listOf(5,1,2),"Coral Lance","Step onto dry land for Undertow. Her snare favors the seaward edge. Watch for the second inland mark.",'5'),
        HuntRoute(4,"Tempest Scribe","Thunderwreath","Storm Glass",listOf(stone,light),
            "Use Chime lift in open air. Climb high into Thunderwreath, more than eight tiles above the surface. Call while airborne.",
            "Quill","Extends high lifts. Correct storm defenses keep the core open longer.","4 Lumen",
            listOf(6,7,11),"Star Squall","Lightning can revisit the previous mark. Leave it clear, then deflect the gust. Aim as the Scribe dives."+CROSS_STEP,'7'),
        HuntRoute(5,"Walking Furnace","Infernum","Cinder Key",listOf(stone,earth,earth),
            "Sink a shaft into Infernum. Leave a way out and stand on settled ground. Mark the landing for the Oracle.",
            "Crucible","Extends core drilling. Correct Ember defense prolongs the opening.","2 iron ore",
            listOf(8,3,7),"Kiln Blast","Stand on earth for Quake. A roof three to five tiles above your feet shields against Ember. Wait for the shell to rise."),
        HuntRoute(6,"Last Sounding","Dreadtide","Trench Lantern",listOf(stone,earth,light),
            "Follow Dreadtide to a submerged shelf. Settle on the bottom with water over your feet and a short path back to shore.",
            "Abyss Lens","Protects against Silence.","2 moss and 1 Lumen",
            listOf(5,4,3),"Trench Break","Undertow covers a wider span and pulls seaward. Make dry ground before impact, then wait for the surge to pass.",'6'),
        HuntRoute(7,"Hollow Choir","Nullbloom seam","Broken Name",listOf(stone,stone),
            "Choose Null at the Chime. Follow violet spires beyond the starting ground. Keep the original floor intact and lamps more than two tiles away to call.",
            "Void Chord","Lengthens attack warnings. Enables the Hollow Mail recipe at the Dawn Forge.","2 Lumen and 1 copper ore",
            listOf(4,9,1),"Binding Hymn","After calling, set Lumen one or two tiles to your side with open air between. Stand beside it for Fracture. The weak point switches sides mid-warning.",'2'),
        HuntRoute(8,"Saint of Wax","Gilded Rot seam","Amber Host",listOf(stone,moss,earth),
            "Choose Rot at the Chime. Find amber buds beyond the starting ground. Leave the natural floor uncut and keep lamps more than two tiles away.",
            "Golden Marrow","Keeps active remedies on summoning. Enables the Marrow Bow recipe at the Dawn Forge.","4 moss",
            listOf(10,1,8),"Waxfire","Stand on moss for Spores. Escape the broad snare, then wait for the orbiting core to settle.",'2'),
        HuntRoute(9,"Star Keeper","Astral Frontier","Winged Dial",listOf(stone,stone,light),
            "After six seals, climb into the Astral Frontier in the upper quarter of the world. Use Bell Tongue lift or wings to stay well above the surface. Call in open sky.",
            "Star Mantle","Longer lifts and a wider perfect dodge window.","3 Lumen and 1 iron ore",
            listOf(11,9,6),"Sky Needle","Leave the falling mark. Fracture shifts sides with each cycle. Counter early as the opening shortens in later phases."),
        HuntRoute(10,"Oracle of Ash","Infernum","Sunless Coal",listOf(stone,light,light),
            "After six seals and a Furnace victory, revisit Infernum. Look for the Oracle on an even column. If the Furnace still answers, follow the violet passage cue one tile sideways, or dig one column over.",
            "Oracle Glass","Protects against Ember.","2 Lumen, 1 copper ore and 1 iron ore",
            listOf(8,11,4),"Final Hush","Meteor can land on the last ember mark. Move before it falls. Save the free Stillwater return for Final Hush.")
    )

    private val attacks=listOf("","Snare","Thorns","Quake","Silence","Undertow","Lightning",
        "Gust","Ember","Fracture","Spores","Meteor")
    fun effect(id:Int)=attacks[id]
    fun answer(id:Int)=if(id%2==1) "Deflect" else "Ground"
    val returns=listOf(
        ReturnArt("Briar bloom",60,listOf(1,2,10),"Your first Bloom hit while wounded restores one hunt life. Once per hunt."),
        ReturnArt("Stillwater",0,listOf(4),"Even an empty focus ring can answer Silence. Aim as soon as the core opens."),
        ReturnArt("Fault line",60,listOf(3,9),"A slow, broad impact. Stay close so the wave arrives before the opening closes."),
        ReturnArt("Riptide",40,listOf(5,7),"The fastest return. Fire down a clear lane after wind or current forces you to reposition."),
        ReturnArt("Nova",90,listOf(6,8,11),"Save focus through the warning. Center the narrow shot on the exposed core for a precise hit.")
    )
    fun art(effect:Int)=returns.first { effect in it.effects }
}

/** Only draw progress from an idle snapshot. In a duel the same fields
 * are health, arena origin and life, including the first windup frame. */
internal class HuntGuide(road:WaterRoad?,private val stock:BackpackCatalog.Snapshot) {
    private val field=road?.takeIf { it.expedition && it.session>0 && it.roots?.dead==false }
    private val idle=field?.wild?.takeIf { it.size==28 && it[0]==0x574c4431 && it[14]==0 && it[26]!=90 }
    private val legacy=field?.scenery?.tabCount==4
    private val chime=idle!=null && idle[22] and 1==0
    private val blight=if(chime) 0 else idle?.get(24) ?: 0
    private val seals=if(blight in 1..2) idle?.let { RootsPanel.victoryMask(it) } ?: 0 else 0
    private val count=Integer.bitCount(seals and 255)
    val station=idle?.get(11)?.takeIf { it in 1..10 } ?: 0
    private val ending=NightfallEnding.read(idle)
    fun claimed(id:Int)=id in 1..10 && seals and (1 shl (id-1))!=0
    fun heading()=when {
        idle==null -> "Continental field notes · return to the trail for live progress"
        chime -> "Start with the Chime · collect 3 stone, then choose Null or Rot on Trail."
        blight !in 1..2 -> "Return to the trail for live progress"
        ending!=null -> "All nine relics · "+ending.title
        else -> (if(blight==1) "Nullbloom" else "Gilded Rot")+" · $count of 7 seals"+
            (if(count>=6) " · Ascension" else " · Six open Ascension")
    }
    fun status(id:Int)=when {
        idle==null -> ""
        id==station && idle[26]==85 -> if(claimed(id)) "Rematch here" else "Call here"
        claimed(id) -> "Relic held"
        id==7 && blight==2 || id==8 && blight==1 -> "Other blight"
        id>=9 && count<6 -> "Needs six seals"
        id==10 && !claimed(5) -> "Defeat Furnace"
        id==station -> "Site found"
        else -> ""
    }
    fun landmark(route:HuntRoute):NightHeading? {
        val code=route.site ?: return null
        val sites=field?.sites ?: return null
        if(idle==null || sites.mask and (1 shl (code-'1'))==0) return null
        return sites.places.firstOrNull { it.code==code }
    }
    fun costs(route:HuntRoute)=if(legacy) listOf(Tile.STONE) else route.cost
    private fun requirements(route:HuntRoute):Map<Tile,Int> {
        val want=costs(route).toMutableList()
        if(chime) repeat(3){want.add(Tile.STONE)}
        return want.groupingBy { it }.eachCount()
    }
    fun recipes(route:HuntRoute)=requirements(route).mapNotNull { (tile,n) ->
        if((stock.material(tile)?.count ?: 0)>=n) return@mapNotNull null
        val plan=when(tile) {
            Tile.STONE -> BackpackCatalog.Plan.PRESS_STONE
            Tile.LUMEN -> BackpackCatalog.Plan.KINDLE_LUMEN
            else -> return@mapNotNull null
        }
        stock.formula(plan.key)
    }
    fun supplies(route:HuntRoute)=requirements(route).map { (tile,n) ->
            val have=stock.material(tile)?.count ?: 0
            val label=when(tile) {
                Tile.LUMEN -> "Lumen"
                Tile.MOSS -> "moss"
                Tile.EARTH -> "earth"
                else -> "stone"
            }
            val need=if(have<n) " · short ${n-have}" else ""
            "$n $label · carrying $have$need"
        }
    fun supplyHeading(route:HuntRoute)=route.offering+if(chime) " + Chime" else ""
}
