// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.*

/** Immutable UI projection of one Rust field page and bounded nearby columns. */
internal class RootsPanel(val page:Int,val p:IntArray,val forest:IntArray,val geology:IntArray,val river:IntArray=IntArray(0),val worn:Int=0,val victories:Int=0,
    val horizon:Int=0,val skyChanges:Int=0,val skyReads:Int=0,val sampledRegion:Int=0,
    val sampleChanges:Int=0,val regionalShare:Int=0,
    val neighbor:Int=0,val approach:Int=0,val shade:Int=0,val zenith:Int=0,
    val riding:Boolean=false,val guarding:Int=0,val ward:Int=0,val guardRest:Int=0,
    val hooked:Boolean=false,val hookX:Int=0,val hookY:Int=0,val hasStag:Boolean=false,
    val focusWord:Int=0,val castX:Int=0,val castY:Int=0,val castWord:Int=0,val cord:IntArray?=null,
    val blight:IntArray?=null,val crouched:Boolean=false,val siteHint:Int=0,val deckRows:LongArray?=null,val ford:Fordlight?=null,val tide:IntArray?=null,
    val storm:Stormglass?=null,private val bankStage:Int=0){
    internal val spore=Sporelight.host(page,p,forest)
    internal val windfall get()=page==1 && !Sporelight.lit(spore) && seedOffer(p)
    val skillKind get()=(focusWord ushr 8) and 15
    val skillReady get()=focusWord and 4096!=0
    val skillName get()=when(skillKind){
        1->"Throw axe"
        2->"Throw blade"
        3->"Ember arrow"
        4->"Frost arrow"
        5->"Storm arrow"
        6->"Bell pulse"
        7->"Briar bloom"
        8->"Stillwater"
        9->"Fault line"
        10->"Riptide"
        11->"Nova"
        else->"Equip arrows"
    }
    companion object {
        const val QUERY=0x52525431
        private const val REST_COST="1 wood"
        private const val STEW_COST="$REST_COST + 1 moss"

        // Read only a current, uncovered Camp offer. Never infer a meal
        // from a visible pair of beds, which may be on the next landing.
        fun thirdBowl(camp:IntArray):String? {
            if(camp.size!=28 || camp[0]!=QUERY || camp[7] !in 1..99 || camp[8]<=0 ||
                camp[13]!=1 || camp[14]!=0 || camp[21]!=0 || camp[27]!=0)return null
            return when {
                camp[10]>0 && (3..6).any { camp[it]==220 } -> "Stew   /   $STEW_COST"
                camp[10]==0 && (3..6).any { camp[it]==221 } -> "Rest   /   $REST_COST"
                else -> null
            }
        }
        // Only for an offered Market 173. Rust owns the bite and actual payout.
        fun catchCopper(timber:Int)=if(timber==0)25 else 125
        // The paid Grove response is queried once on pickup. Show what
        // actually fit, including split logs and an almost full seed pouch.
        fun logReceipt(before:IntArray,after:IntArray):String? {
            if(before.size!=28 || after.size!=28 || before[0]!=QUERY || after[0]!=QUERY ||
                !(3..6).any { before[it]==125 } || before[8] !in 0..998 ||
                after[8] !in (before[8]+1)..999 || before[25] !in 0..99 ||
                after[25] !in before[25]..99)return null
            val logs=after[8]-before[8]
            val seeds=after[25]-before[25]
            if(logs>before[27] || seeds>2)return null
            val reward=when {
                logs<before[27] && seeds==0 -> "Pile remains"
                logs!=before[27] -> return null
                seeds==2 -> "+2 seeds"
                seeds==1 -> "+1 seed"
                after[25]==99 -> "Seeds full"
                else -> return null
            }
            return "+$logs timber   /   $reward"
        }
        private fun seedOffer(p:IntArray)=p.size==28 && p[0]==QUERY && p[7]>0 &&
            p[9] in 1..2 && p[10]==1 && p[17] in 2..3 && p[18] in 1..20 &&
            p[19]>0 && p[19]==p[20] && p[24]>0 && p[25] in 0..98 &&
            (3..6).any { p[it]==131 }

        // An offer may expire between opening the panel and tapping it.
        // Announce the actual harvest independently of optional artwork.
        fun windfallReceipt(before:IntArray,after:IntArray,moss:Int,newMoss:Int):String? {
            if(!seedOffer(before) || after.size!=28 || after[0]!=QUERY || after[7]<=0 ||
                after[8]!=before[8] || after[9]!=before[9] || after[24]!=before[24]-1 ||
                after[25]!=before[25]+1 || moss !in 0..8190 || newMoss!=moss+2)return null
            return "Windfall   /   +1 seed   +2 moss"
        }

        // WLD1 word 12 is boss health throughout a hunt, including the
        // first tick before state 1. Never mistake health for a victory.
        fun victoryMask(wild:IntArray):Int {
            if(wild.size!=28 || wild[0]!=0x574c4431 || wild[14]!=0 || wild[26]==90) return 0
            val mask=wild[12]
            // Only the first eight bosses count towards Ascension.
            // A later Star Warden or Cinder Oracle still leaves a chime.
            return if(mask in 1..1023 && Integer.bitCount(mask and 255)==wild[23]) mask else 0
        }
        val tabs=arrayOf("Trail","Grove","Dig","Market","River","Kit")
        val species=arrayOf("Clearing", "Orbit arbor", "Mist pear", "Sail cedar", "Belfry plane", "Fork ash", "Tide mangrove", "Abyss fan", "Wickwillow", "Chime acacia", "Cistern tree", "Frost larch", "Banner poplar", "Moon fir", "Cathedral root", "Bellcap giant", "Glasswood", "Hush yew", "Archive fig", "Coalroot", "Cinder cypress")
    }
    val tabCount get()=if(river.getOrNull(9) in 1..4)6 else 4
    val open get()=page!=0
    val dead get()=p[7]==0
    private val retired get()=dead && page==3 && p[27] and 64!=0
    fun verb(side:Int)=if(side in 6..9) p[side-3] else 0
    // Reuse the live Dig tab as a second leaf. Existing tab hit boxes
    // remain stable, including on the four-tab Continental layout.
    private val homeMarket get()=page==3 && !dead && p[27] and 129==129
    fun navigation(side:Int)=when {
        page==2 && side==12 -> 16
        homeMarket && side==13 -> 18
        else -> side
    }
    fun enabled(side:Int)=when(side){
        16 -> !dead && page==2
        18 -> homeMarket
        in 10 until 10+tabCount -> !dead && side-10!=page
        in 6..9 -> open && verb(side)!=0
        else -> false
    }
    // Market only. Bits 22..24 of its receipt are the live, usable loft count.
    internal val boards get()=if(homeMarket)(p[27] ushr 22) and 7 else 0
    private val logPrice get()=if(boards>=4)120 else 100
    private val copper get()=(p[12].toLong() shl 32) or (p[11].toLong() and 0xffffffffL)
    private fun quote(item:String,delta:Int)=item+" "+(if(delta>0)"+" else "")+delta+"C = "+(copper+delta)
    fun label(side:Int)=if(navigation(side)==16)"Camp" else if(navigation(side)==18)"Loft" else if(side in 10 until 10+tabCount) tabs[side-10] else when(verb(side)){
        120->"Branch";121->"Bark cord";122->"Flake";123->"Make axe";124->"Chop"
        125->"Take logs";126->"Plant";127->"Hone 1W";128->"Brace 3W";129->"Stair 2W";130->"Reset edge";131->when {
            windfall -> "Prune +seed"
            Sporelight.lit(spore) -> "Prune +Lumen"
            else -> "Prune +2 moss"
        }
        Sporelight.TEND->"Feed 1 moss"
        132->"Stow 1W";133->"Take 1W";134->"Stow "+p[17]+"W";135->"Take "+p[18]+"W"
        144->"Dig down";145->"Footway";146->"Cut plug";147->"Brace 1W";148->"Unbrace"
        149->"Dig free";150->"Wall 1W";151->"Lift wall";152->"Pour sand";153->"Step up";154->"Fit lamp"
        155->"Fire W +"+abs(p[9]);156->"Fire E +"+abs(p[9])
        157->"Rain +1";158->"Frost +1"
        176->quote("2Lumen",44)
        in 210..214, in 225..229->kitLabel(verb(side))
        206->"Bore home";207->"Lift grate";208->"Recall lamp";209->if(p[8]>0)"Brace 1W" else "Bed 1 soil"
        204->"Flint knife";205->"Copper pick"
        190->"Open gate";191->"Shut gate";192->"Fit Seal";193->if(p[18]>0)"Lift marl" else "Nodule"
        194->"Forge pick";195->"Set grate";196->"Lift grate";197->"Float lamp"
        198->"Dam outlet";199->"Clear dam";200->"Fix bed";201->"Drain roots";202->"Prime mill";203->"Fit inlet"
        160->"Respawn";161->"Recover";162->"Coins";163->quote("Sell1",logPrice);164->quote("Lamp",if(boards>0)-25 else -40)
        165->quote("Soil2",if(boards>=4)-8 else -10);166->quote("Sell"+p[8],logPrice*p[8]);167->quote("Log",-150);168->"New scout"
        169->if(GlassfinCatch.offered(p))"Cast in pan" else "Cast line"
        170->if(GlassfinCatch.ready(p))"Reel + flint" else "Reel +1 Lumen"
        171->"Cook +"+min(60,100-p[7]);172->quote("Heal +"+min(if(boards>=2)70 else 40,100-p[7]),-20)
        173->quote(if(p[8]==0)"Fresh" else "Cook",catchCopper(p[8]))
        174->"Net +2 Lumen";175->if(OceanLine.pearl(p))"Haul +2 Cu ore" else "Haul +1 Cu ore"
        215->"Build "+p[22]+"W "+p[23]+"S";216->"Panel 1W";217->"Lift +"+p[9]+"W"
        218->"Set home";219->"Use spawn";220->"Stew +"+min(40,100-p[7]);221->"Rest +"+min(15,100-p[7])
        222->"Brace 1W";223->"Unbrace";224->"Cut roof"
        265->"Span 3W";266->"Lift +3W"
        else->""
    }
    fun extraSide(f:Float,line:Int):Int=when{
        line==2 -> navigation(10+(f*tabCount).toInt().coerceIn(0,tabCount-1))
        line==1 && open -> 6+(f*4).toInt().coerceIn(0,3)
        else->0
    }
    private fun dir(d:Int)=when{d<0->"W "+(-d);d>0->"E "+d;else->"here"}
    private fun material(i:Int)=when(i){
        1->"Topsoil";2->"Loam";3->"Packed dirt";4->"Peat";5->"Mud";6->"Red clay"
        7->"Pale clay";8->"Silt";9->"Loose sand";10->"Sandstone";11->"Shale";12->"Limestone"
        13->"Basalt";14->"Timber brace";else->"Air"
    }
    private fun has(bit:Int)=p[10] and bit!=0
    private fun works()=when(p[9]){1->"High Leat";2->"Orchard";3->"Dry Engine";else->"Old inlet"}
    val title get()=when{
        page==8->"Timber loft   /   "+p[9]+" of 6"
        page==6->when{
            p[14]!=0->"Buried   /   Open Dig"
            p[17]==1->"Home   /   Life "+p[7]
            p[27]==1->"Cabin   /   Life "+p[7]
            p[21]!=0->"Under cover   /   Life "+p[7]
            thirdBowl(p)!=null->"Third bowl   /   Life "+p[7]
            else->(if(p[26]!=0)"Rain" else "Camp")+"   /   Life "+p[7]
        }
        page==5->kitTitle()
        page==4 -> works()+"   /   "+if(!has(1))dir(p[15]-p[17]) else if(p[14]>0)"Wheel "+p[14]+" rpm" else "Still"

        retired->"Hero retired"
        dead->"Buried under sand"
        page==1 && p[9]==0->"A branch, cord and edge"
        page==1 && p[17]==0->if(p[26]!=0)"Trunk   /   "+dir(p[26]) else "Seek a wooded bank"
        page==1->species.getOrNull(p[18]).orEmpty()+"  /  "+when(p[17]){
            1->"Sapling";4->"Falling";5->p[27].toString()+" logs";6->"Stump";7->"Stair";else->""+p[19]+" of "+p[20]}
        page==2 && p[14]>0->"Buried  /  Dig free!"
        page==2 && p[17]==3->"Move clear  /  "+((p[18]+59)/60)+"s"
        page==2 && p[17]==4->"Sand falling"
        page==2 && abs(p[9])==5->"Rain kiln   /   "+if(p[9]<0)"West" else "East"
        page==2 && abs(p[9]) in 2..4->Delve.title(p[9])
        page==2 ->material(p[23])+"  /  "+when(p[17]){2->"Loose roof";5->"Braced";6->"Settled";else->"Wood "+p[8]}
        page==3 && GlassfinCatch.ready(p)->"Glassfin   /   Golden scale"
        page==3 && GlassfinCatch.active(p)->if(p[27] and 1024!=0)"Glassfin   /   A bite!" else "Glassfin   /   Hold still"
        page==3 && GlassfinCatch.offered(p)->"Glassfin   /   Siltbell pan"
        page==3 && OceanLine.present(p[27])->OceanLine.title(p)
        page==3 && p[27] and 1024!=0->"A bite!   /   Life "+p[7]
        page==3 && OceanLine.watched(p,bankStage)->"Sedge   /   Watching your line"
        page==3 && OceanLine.lantern(p[27]) && p[27] and 512!=0->"Fish in the lamplight"
        page==3 && p[27] and 512!=0->"Line in water   /   Stay on the bank"
        page==3 && p[27] and 128!=0->"Home stall   /   Life "+p[7]+"   /   "+copper+"C"
        page==3 && p[27] and 256!=0->"Fishing bank   /   Life "+p[7]
        p[13]>0->"Pack   /   "+p[21]+", "+p[22]
        else->"Wood "+p[8]+"   /   "+copper+" copper"
    }
    private fun homeBearing():String {
        if(p[17]==0) return "Spawn"
        val dx=p[18]-p[15]
        val dy=p[19]-p[16]
        val label=if(p[17]==3)"Repair" else "Home"
        val across=if(dx==0 && dy!=0) "" else " "+dir(dx)
        val level=when{dy<0->" Up "+(-dy);dy>0->" Down "+dy;else->""}
        return label+across+level
    }
    val detail get()=when{
        page==8->"Carrying "+p[8]+" wood   /   Stored "+p[9]
        page==6->thirdBowl(p) ?: if(p[17]>=2)homeBearing()+"   /   "+p[8]+"W "+p[20]+"S "+p[10]+"M"
            else "Wood "+p[8]+"   Soil "+p[20]+"   Moss "+p[10]+"   /   "+homeBearing()
        page==5->kitDetail()
        page==4->waterDetail()
        dead->"Pack   "+p[23]+" wood   "+p[24]+"C   "+p[25]+" tiles"
        page==1 && p[9]==0->"Gathered "+Integer.bitCount(p[23])+" of 3   /   use the bank"
        page==1->"Axe "+p[24]+"   Wood "+p[8]+"   Seeds "+p[25]
        page==2 && abs(p[9])==5->when(p[10]){
            2->"Make room for Lumen"
            5->"Bring 2 stone and 1 wood"
            6->"2 stone + 1 wood + 1 frost arrow"
            7->"Open rain or equip bow and frost arrows"
            else->"2 stone + 1 wood   /   Rain cools glass"
        }
        page==2 && abs(p[9]) in 2..4->Delve.recipe(p[9],p[10])
        page==2 && p[22]==2 && p[10]==4->"Dig down with moss to find glass seams"
        page==2 && p[22]==2->"No gallery found nearby"
        page==3 && GlassfinCatch.ready(p)->"Reel now   /   1 moss for Lumen and flint"
        page==3 && GlassfinCatch.active(p) && (3..6).any { p[it]==170 }->"Reel for Lumen or wait for gold"
        page==3 && GlassfinCatch.active(p) && p[27] and 1024==0->"Stay on the sill   /   Watch the lure"
        page==3 && GlassfinCatch.offered(p)->"Cast for 1 moss   /   Pay on the catch"
        page==3 && OceanLine.present(p[27])->OceanLine.hint(p)
        homeMarket && (3..6).any { p[it]==176 }->"Wick   /   44C for two Lumen"
        homeMarket->LanternHouse.greeting(boards,p[7])
        page==2->"Shaft X "+p[21]+"   Floor "+p[22]+"   Soil "+p[24]
        else->""+p[15]+"G  "+p[16]+"S  "+p[17]+"B  "+p[18]+"C"
    }
    // Use the same balance words as the market. A live bite or hazard keeps
    // the whole line. No additional panel or touch target on the field.
    private fun bankLine(hint:String):String = if(copper<0)hint else "$copper copper  /  $hint"
    // On Trail, p belongs to Grove. Only the live Market quote paired
    // with the current Rust rod word may speak for the line there.
    val lineHint: String? get() {
        if (page != 0 || castX !in 601..612 || castY != 0 || castWord != 0 || dead) return null
        val q = tide ?: return null
        if (q.size != 28 || q[0] != QUERY || q[7] !in 1..100 || q[27] and 768 != 768 ||
            (q[27] and 1024 != 0) != (castX >= 609)) return null
        return fishingHint(q)
    }

    private fun fishingHint(q: IntArray): String {
        if (OceanLine.present(q[27])) return OceanLine.hint(q)
        if (OceanLine.watched(q,bankStage)) return "Walk home   /   Return at the amber flag"
        if (q[27] and 1024 == 0 && OceanLine.shaded(q)) {
            return if (q[27] and 2048 == 0) "Bring 1 moss for bait"
            else "Shade   /   +3s to reel   /   1 moss per catch"
        }
        if (q[27] and 1024 == 0) return "Wait for the bite   /   Pay 1 moss on the catch"
        val reel = (3..6).any { q[it] == 170 }
        val cook = (3..6).any { q[it] == 171 }
        val sell = (3..6).any { q[it] == 173 }
        val take = if (page == 0) "Fish" else "Reel"
        return when {
            GlassfinCatch.ready(q) -> "Glassfin!   /   $take for Lumen and flint"
            reel && sell -> "Bite!   $take +1 Lumen   /   Market +${catchCopper(q[8])}C"
            reel && cook -> "Bite!   $take +1 Lumen   /   Cook to heal"
            reel -> "Bite!   /   $take for 1 Lumen"
            sell -> "Bite!   /   Market pays ${catchCopper(q[8])}C for "+if(q[8]==0)"fresh fish" else "cooked fish"
            cook -> "Bite!   /   Cook with 1 wood to heal"
            q[27] and 2048 == 0 -> "Bring 1 moss for bait"
            else -> "Make room for Lumen"
        }
    }

    // The live ribbon draws action names, not the detail line. Keep the
    // cost beside the bearing without repeating it in the spoken panel.
    val fieldCaption get()=if(page==6 && p[17] in 2..3 && thirdBowl(p)!=null) {
        val cost=if(p[10]>0)STEW_COST else REST_COST
        cost+" · "+homeBearing()+if(p[17]==3)" · Spawn active" else ""
    } else status

    val status get()=when{
        page==8->when{
            p[13]==0->"Build a cabin and set it as home"
            p[13]==2->"Return to your home at "+p[15]+", "+p[16]
            p[13]==3->"Repair your cabin in Camp to reach the loft"
            p[13]!=1->"Stand on solid ground inside your home"
            p[9]==6->"Loft full   /   Regular deliveries"
            p[9]==0 && p[8]==0->"Cut a tree in Grove and bring home the logs"
            p[19]==0->"No space for another panel"
            else->LanternHouse.next(p[9])
        }
        page==6->when{
            p[14]!=0->"Open Dig and dig free"
            p[13]==0->"Stand on solid ground"
            // The full panel and accessibility description already include the price.
            p[17] in 2..3 && thirdBowl(p)!=null->homeBearing()+if(p[17]==3)"   /   Spawn active" else ""
            p[17]==3->"Damaged home   /   Spawn will receive you"
            (3..6).any { p[it]==220 }->"Stew costs one moss and one wood"
            (3..6).any { p[it]==221 }->"Rest costs one wood   /   Add moss for stew"
            p[27]==1 && p[17]==1 && victories!=0->"Home chimes   /   Victories "+Integer.bitCount(victories)
            p[27]==1 && p[17]==1->"Your shelter is the active return point"
            p[27]==1->"Set home on the surface away from spawn"
            (3..6).any { p[it]==266 }->"Jump up through the span   /   Push down to drop"
            (3..6).any { p[it]==265 }->"Span   /   Three wood builds a high walkway"
            p[22]<0->"Find three level dry blocks clear of trees"
            else->"Cabin needs "+p[22]+" wood and "+p[23]+" soil"
        }
        page==5->kitStatus()
        page==4->waterStatus()
        retired->if(p[27] and 16!=0)"No safe landing at home" else "New scout continues as the Surveyor"
        dead->"A cave-in took your pack. Your axe is safe."
        page==1 && p[9]==0->"Choose each material, then bind the axe"
        page==1 && p[17]==1 && (3..6).any { p[it]==Sporelight.TEND }->
            "Feed the gills to help the shoot grow sooner"
        page==1 && p[17]==1->"Stand clear while it grows, then prune for bait"
        windfall->"Prune for 1 seed and 2 moss. A shoot stays."
        page==1 && spore!=0->Sporelight.hint(spore,p)
        page==1 && (3..6).any { p[it]==131 }->"Prune for moss and leave a living shoot"
        page==1 && (3..6).any { p[it]==126 }->"Plant a seed, then prune the grown tree for bait"
        page==1 && (3..6).any { p[it]==124 }->"Chop or aim at the trunk with Smart Cursor"
        page==1 && (3..6).any { p[it]==125 }->"Take logs or tap the pile with Smart Cursor"
        page==1 && p[17]==5->"Take the wood. The stump will grow back."
        page==1 && p[17]==6->"Try planting nearby or take timber to Market"
        page==1->"Tap Chop near a trunk   /   W means wood"
        page==2 && p[14]>0->"Trapped   /   dig free before life runs out"
        page==2 && p[17] in 3..4->"Clear sand at X "+p[26]+"   /   Y "+p[27]
        page==2 && p[17]==2->"Brace first   /   the east passage can bury you"
        page==2 && p[17]==5->"The wooden brace is bearing the load"
        page==2 && abs(p[9])==5->"Quench lamp glass   /   +1 Lumen"
        page==2 && abs(p[9]) in 2..4->"Wick buys pairs   /   Glow knot uses one"
        page==2->"Dig at the shaft   /   Camp builds a shelter"
        page==3 && p[27] and 512!=0->fishingHint(p)
        page==3 && OceanLine.present(p[27])->OceanLine.hint(p)
        page==3 && (3..6).any { p[it]==173 }->if(p[8]==0)"Sell fresh fish for 25C   /   1 moss" else "Sell cooked fish for 1 moss and 1 wood"
        page==3 && p[27] and 1024!=0->"Reel for lamp oil   /   Cooking also costs 1 wood"
        page==3 && p[27] and 256!=0 && p[27] and 2048==0->bankLine("Bring 1 moss for bait")
        page==3 && OceanLine.shaded(p)->bankLine(if(OceanLine.lantern(p[27]))
            "Half the wait · Shade +3s" else "Shade · +3s to reel")
        page==3 && OceanLine.lantern(p[27]) && (3..6).any { p[it]==169 }->bankLine("Lit bank · Half the wait")
        page==3 && p[27] and 256!=0 && (3..6).any { p[it]==169 }->bankLine("1 moss per catch, faster in rain")
        page==3 && (3..6).any { p[it]==169 }->"Catch with 1 moss   /   Rain brings quicker bites"
        homeMarket->LanternHouse.next(boards)
        page==3 && p[27] and 128!=0->"Loft stores timber   /   Healer charges 20 copper"
        p[13]>0->"Recover "+p[23]+" wood, "+p[25]+" tiles, "+p[24]+" copper"
        p[27] and 1!=0->"100C per log   /   Lamps "+p[26]+"   Soil "+p[9]+" pairs   /   Room "+p[14]+" and "+p[10]
        else->"Return to the stall at "+p[19]+", "+p[20]
    }
    // Market encodes only signed offsets to the live float. The player
    // and water positions use the exact terrain camera, including negatives.
    fun drawCast(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,px:Double,py:Double,tick:Long,
                 ids:ShortArray?=null,left:Int=0,top:Int=0,cols:Int=0,
                 rod:TrailPose?=null,heroX:Float=0f,heroY:Float=0f,deferRod:Boolean=false) {
        if(!u.isFinite() || u<=0f)return
        if(page==2) {
            if(abs(p[9])==5) Delve.kiln(b,mx,my,cx,cy,u,px,py,tick,p[9],p[10])
            else Delve.draw(b,mx,my,cx,cy,u,px,py,tick,p[9],p[10]==0)
            return
        }
        // Both panels retain a world-space anchor from this frame's Rust receipt.
        val loft=page==8 && p[13]==1
        val furnished=if(loft)p[9] else boards
        if(rod==null && furnished in 1..6 && b.canFitScene(88)){
            val x=if(loft)p[15] else p[19]
            val y=if(loft)p[16] else p[20]
            LanternHouse.draw(b,mx+(x+.5-cx).toFloat()*u,my+(y-cy).toFloat()*u,
                u,tick,furnished,p[7])
        }
        if(deferRod || !b.canFitScene(21))return
        val quote=if(page==3)p else tide?.takeIf { rod!=null } ?: return
        if(quote.size!=28 || quote[27] and 512==0)return
        val dx=(quote[27] ushr 12 and 7)-2
        val dy=(quote[27] ushr 15 and 3)-1
        if(dx==0 || dx !in -2..2 || dy !in -1..1)return
        val col=floor(px)+dx
        val row=round(py+.72)+dy
        val endX=mx+(col+.5-cx).toFloat()*u
        val waterTop=my+(row-cy).toFloat()*u
        if(!endX.isFinite() || !waterTop.isFinite() || endX-u*.5f<0f || endX+u*.5f>2*mx ||
            waterTop<0f || waterTop+u>2*my)return
        // The published layer and this cast share a camera and a simulation
        // snapshot. Legacy callers without a raster retain full-height water.
        val fill=if(ids==null)15 else OceanLine.fill(ids,left,top,cols,col.toInt(),row.toInt())
        if(fill<4)return
        val surface=waterTop+u-u*(fill/15f)
        val bite=quote[27] and 1024!=0
        val wave=sin((tick%180)*(.034906585f*if(bite)10f else 3f))
        val d=dx.sign.toFloat()
        val handX=mx+(px-cx).toFloat()*u+d*.14f*u
        val handY=my+(py-cy).toFloat()*u
        val endY=surface+u*(if(bite).06f+.13f*wave else .025f*wave)
        val fitted=rod?.takeIf { it.tidehand && heroX.isFinite() && heroY.isFinite() }
        val tipX=if(fitted!=null)heroX+d*(TidehandArt.tipX(fitted)+.5f)*u/32f else handX+d*.59f*u
        val tipY=if(fitted!=null)heroY+(TidehandArt.tipY(fitted)+.5f)*u/32f else handY-u*(if(bite).55f else .73f)
        val stroke=max(1f,u*.045f)
        val thread=if(fitted==null)stroke else max(.82f,u*.016f)
        val samples=if(fitted==null)10 else if(b.canFitScene(53))48 else if(b.canFitScene(33))28 else 16
        // The rod and line remain attached as the player shifts in the cell.
        fun strand(x:Float,y:Float,targetX:Float,targetY:Float,sag:Float,n:Int,color:Int){
            var a=x
            var c=y
            for(i in 1..n){
                val t=i.toFloat()/n
                val xx=x+(targetX-x)*t
                val yy=y+(targetY-y)*t+4f*sag*t*(1-t)
                val inset=if(fitted==null)0f else thread*.5f
                b.rect(min(a,xx)-inset,min(c,yy)-inset,max(a,xx)+thread-inset,max(c,yy)+thread-inset,color)
                a=xx
                c=yy
            }
        }
        if(fitted==null)strand(handX,handY,tipX,tipY,0f,6,0xffbd8549.toInt())
        strand(tipX,tipY,endX,endY,if(bite)0f else .31f*u,samples,
            if(fitted==null)0xc4d3e2dc.toInt() else 0x9fe7f4df.toInt())
        // Only the pose and wet cell from this frame can carry a minnow.
        // A lamp changes its stripe instead of drawing a second fish.
        val minnow=ids!=null && castX in 601..612 && castY==0 && castWord==0 &&
            bite==(castX>=609) && OceanLine.drawMinnow(quote,b,endX,surface,u,tick)
        val accent=if(bite)0xffffb155.toInt() else 0xff87eec4.toInt()
        b.rect(endX-.08f*u,endY-.32f*u,endX+.08f*u,endY+.03f*u,0xff25213a.toInt())
        b.rect(endX-.05f*u,endY-.29f*u,endX+.05f*u,endY-.13f*u,accent)
        b.rect(endX-.05f*u,endY-.13f*u,endX+.05f*u,endY-.04f*u,0xfffff2ce.toInt())
        val span=u*(.22f+if(bite).18f+.12f*wave else .04f*wave)
        for(side in -1..1 step 2) {
            val edge=endX+side*span
            b.rect(edge-.11f*u,endY,edge+.11f*u,endY+stroke,accent)
        }
        if(minnow)return
        if(GlassfinCatch.active(quote)) {
            // The pan lies one whole row below the float cell. Its upper
            // waterline may move, but the two submerged cells must be full.
            // A lamp can hasten the bite without adding a second fish.
            val peer=endX+d*u
            val below=row.toInt()+1
            if(ids!=null && waterTop+2*u<=2*my && peer-u*.5f>=0f && peer+u*.5f<=2*mx &&
                OceanLine.fill(ids,left,top,cols,col.toInt(),below)==15 &&
                OceanLine.fill(ids,left,top,cols,col.toInt()+dx.sign,below)==15)
                Glassfin.draw(b,endX,waterTop+u,u,tick,dx.sign,GlassfinCatch.ready(quote))
            return
        }
        if(OceanLine.present(quote[27]) && (waterTop+2*u>2*my ||
            ids!=null && OceanLine.fill(ids,left,top,cols,col.toInt(),row.toInt()+1)!=15))return
        OceanLine.drawCast(quote,b,endX,surface,u,tick,fill)
    }
    fun bar(b:LumenQuadBatch,font:LumenUiAtlas,x:Float,y:Float,w:Float,h:Float) =
        FieldStrip.draw(this,b,font,x,y,w,h)
}
