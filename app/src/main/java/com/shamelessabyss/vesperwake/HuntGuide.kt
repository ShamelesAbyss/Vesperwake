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
            "Call in open air over Thunderwreath, more than eight tiles up. Or build a perch of three stone across, at least three tiles above ground. Leave six tiles clear above and two below each wing. Stand in the middle in rain.",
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
            "Follow violet spires beyond the starting ground. Keep the original floor intact and lamps more than two tiles away to call.",
            "Void Chord","Lengthens attack warnings. Enables the Hollow Mail recipe at the Dawn Forge.","2 Lumen and 1 copper ore",
            listOf(4,9,1),"Binding Hymn","After calling, set Lumen one or two tiles to your side with open air between. Stand beside it for Fracture. The weak point switches sides mid-warning.",'2'),
        HuntRoute(8,"Saint of Wax","Gilded Rot seam","Amber Host",listOf(stone,moss,earth),
            "Find amber buds beyond the starting ground. Leave the natural floor uncut and keep lamps more than two tiles away.",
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
    private val blight=idle?.get(24) ?: 0
    // A birthbound world already has a blight. Only an older, unbound
    // world must choose one before a hunt. The live Trail owns readiness.
    val optionalChime=chime && blight in 1..3
    private val needsChoice=chime && blight==0
    private val seals=if(!chime && blight in 1..3) idle?.let { RootsPanel.victoryMask(it) } ?: 0 else 0
    private val count=Integer.bitCount(seals and 255)
    val station=idle?.get(11)?.takeIf { it in 1..10 } ?: 0
    private val ending=NightfallEnding.read(idle)
    fun claimed(id:Int)=id in 1..10 && seals and (1 shl (id-1))!=0
    fun heading()=when {
        idle==null -> "Continental field notes · return to the trail for live progress"
        needsChoice -> "Start with the Chime · collect 3 stone, then choose Null or Rot on Trail."
        blight !in 1..3 -> "Return to the trail for live progress"
        optionalChime -> SeamGarden.name(blight)+" · Chime optional"
        ending!=null -> (if(blight==3) "All ten relics" else "All nine relics")+" · "+ending.title
        else -> SeamGarden.name(blight)+" · $count of "+(if(blight==3)8 else 7)+" seals"+
            (if(count>=6) " · Ascension" else " · Six open Ascension")
    }

    fun absent(id:Int)=id==7 && blight==2 || id==8 && blight==1
    fun canCall(id:Int)=id in 1..10 && id==station && blight in 1..3 && !absent(id) &&
        (if(chime) field?.firstHunt==true else idle?.get(26)==85)
    val sign:HuntRoute? get() {
        if(!optionalChime || idle==null)return null
        val target=SeamGarden.bearingTarget(idle)
        return if(target in 7..8)HuntNotes.routes[target-1] else null
    }

    fun objective():String {
        if(ending!=null)return "Open Pause to read your ending. All your rematches carry its gift."
        sign?.let { route ->
            val clue=if(route.id==7)"Your stones ring hollow near violet spires."
                else "Your moss smells of honey near the amber buds."
            return "$clue "+checkNotNull(band(route))+" Leave the ground intact. Only taking the relic spends the offering."
        }
        val opening=when {
            idle==null -> return "Back on Trail, open Hunts to check this world’s seals and the nearest call site."
            needsChoice -> "The first Chime choice in this older world is permanent. Null leads to the Choir. Rot leads to the Saint."
            optionalChime -> "Bring the offering to a hunt site. Your first relic grants lift and deeper cuts. For those tools sooner, spend 3 stone on the Chime."
            SeamGarden.contested(idle) -> "This bank is contested. Rain or water draws out the Saint. Dry ground calls the Choir."
            else -> ""
        }
        val goal=when(blight) {
            1->"Follow violet spires to the Hollow Choir."
            2->"Follow amber buds to the Saint of Wax."
            3->"Hunt both the Hollow Choir and the Saint of Wax. The crystal chamber and the orchard keep their own colors even in rain."
            else->""
        }
        val finish=when {
            blight==3 -> "Claim eight seals, the Star Mantle and Oracle Glass."
            else -> "Claim seven seals, the Star Mantle and Oracle Glass."
        }
        return listOf(opening,goal,finish).filter(String::isNotBlank).joinToString(" ")
    }

    val next:HuntRoute? get() {
        val p=idle ?: return null
        if(ending!=null || blight !in 0..3) return null
        fun eligible(id:Int)=!absent(id) && !claimed(id) && (id<9 || count>=6) && (id!=10 || claimed(5))
        val trace=sign
        val suggested=when {
            station!=0 && eligible(station)->station
            trace!=null->trace.id
            !claimed(1)->1
            !claimed(2)->2
            SeamGarden.bearingTarget(p)!=0->SeamGarden.bearingTarget(p)
            else->HuntNotes.routes.firstOrNull { eligible(it.id) }?.id ?: return null
        }
        return HuntNotes.routes[suggested-1]
    }

    fun band(route:HuntRoute):String? {
        if(idle==null || SeamGarden.bearingTarget(idle)!=route.id)return null
        val dx=idle[13]
        return when {
            dx==0->"You are in the band."
            dx== -1->"The band is one tile west."
            dx==1->"The band is one tile east."
            dx<0->"The band is ${-dx} tiles west."
            else->"The band is $dx tiles east."
        }
    }

    fun harvest():String? {
        if(idle==null || idle[22] and 8==0)return null
        val violet=claimed(7) && !absent(7)
        val gold=claimed(8) && !absent(8)
        if(!violet && !gold)return null
        return buildList {
            if(violet)add("Mine a ripe violet orchid in stone for one crystal.")
            if(gold)add("Mine a ripe gold vine in soil for one amber.")
            if(violet && gold && blight==3)add("A ripe surface bloom on a contested bank gives both.")
            add("Kit holds five of each. Leave space before you mine.")
        }.joinToString(" ")
    }

    fun directions(route:HuntRoute):String {
        if(absent(route.id))return if(route.id==7)
            "This world has Gilded Rot. Track the Saint of Wax for Golden Marrow and the Marrow Bow."
            else "This world has Nullbloom. Track the Hollow Choir for Void Chord and Hollow Mail."
        val prep=when {
            !needsChoice->""
            route.id==7->"Choose Chime / Null on Trail for 3 stone. "
            route.id==8->"Choose Chime / Rot on Trail for 3 stone. "
            else->"First, spend 3 stone on either Chime choice in Trail. "
        }
        val band=band(route)?.plus(" ").orEmpty()
        val refuge=when {
            blight!=3 -> ""
            route.id==7 -> "In Convergence, seek the crystal chamber or a dry contested bank. "
            route.id==8 -> "In Convergence, seek the orchard or a wet contested bank. "
            else -> ""
        }
        return prep+band+refuge+route.route
    }

    // A missing relic and a shortage share one Kit index reason. Use
    // checked idle history to decide where to send the player.
    fun missingHunt(item:Int):HuntRoute? {
        val boss=dawnHunt(item)
        return if(idle!=null && boss>0 && !claimed(boss) && !absent(boss))
            HuntNotes.routes[boss-1] else null
    }
    fun alternative(item:Int)=when {
        item==22 && blight==2->23
        item==23 && blight==1->22
        else->0
    }
    fun status(id:Int)=when {
        idle==null -> ""
        absent(id) -> "Other blight"
        canCall(id) -> if(claimed(id)) "Rematch here" else "Call here"
        claimed(id) -> "Relic held"
        id>=9 && count<6 -> "Needs six seals"
        id==10 && !claimed(5) -> "Defeat Furnace"
        id==station -> "Site found"
        else -> ""
    }
    fun landmark(route:HuntRoute):NightHeading? {
        if(absent(route.id))return null
        val code=if(blight==3 && route.id==8) '1' else route.site ?: return null
        val sites=field?.sites ?: return null
        if(idle==null || sites.mask and (1 shl (code-'1'))==0) return null
        return sites.places.firstOrNull { it.code==code }
    }
    fun costs(route:HuntRoute)=if(legacy) listOf(Tile.STONE) else route.cost
    private fun requirements(route:HuntRoute):Map<Tile,Int> {
        val want=costs(route).toMutableList()
        if(needsChoice) repeat(3){want.add(Tile.STONE)}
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
            // Compare the two routes only while the shortcut is offered.
            // Its cost must never affect the hunt's recipe links or deficit.
            val extra=if(tile==Tile.STONE && optionalChime && route.id<=8 && idle?.get(9)==99 &&
                !canCall(route.id) && have in n until n+3)
                "\nOptional Chime first · short ${n+3-have} stone for both" else ""
            "$n $label · carrying $have$need$extra"
        }
    fun supplyHeading(route:HuntRoute)=route.offering+if(needsChoice) " + Chime" else ""
}
