// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** One ordered read on the paused world's worker. The sheet can navigate to a
 * live Roots page but never stores or submits the verbs or their revisions. */
internal class NightStores private constructor(
    val supplies:List<String>, val market:List<String>, val recovery:List<String>,
    val cabin:List<String>, val home:Location?, val dropped:Location?, val stall:Stall?,
    val suppliesAtHand:Carried, val session:Long, val claimed:ClaimedCairn?, val grazers:Grazers?
) {
    /** Parallel display data from the very same paused pages. A missing
     * page must never be mistaken for an empty stack. No edit or revision. */
    data class Carried(val timber:Int?,val tier:Int?,val flint:Int?,val copperOre:Int?,val iron:Int?,
                       val silver:Int?,val slag:Int?,val crystal:Int?,val amber:Int?,val river:RiverOffer?)
    enum class RiverOffer { FLINT, COPPER, NONE }
    data class Location(val label:String,val x:Int,val y:Int)

    // BRD1 is also the chart's source for Nest. Carry only the story and
    // location into the journal. An offer always needs a fresh Field report.
    data class Grazers(val species:String?,val nest:Location?)

    /** VLR1 describes a past claim. Only the original mouth is a
     * destination. Never substitute a live VLT1 seal or a proposed shaft. */
    class ClaimedCairn private constructor(val total:Int,val mouth:Location,val depth:Int,
                                          val family:Int,val amount:Int) {
        companion object {
            const val PAGE=123
            const val LABEL="Drystone cairn · empty"
            fun read(p:IntArray?):ClaimedCairn? {
                if(p==null || p.size!=28 || p[0]!=0x564c5231 || p[1] !in 1..2048 ||
                    p[2] !in -65536..65535 || p[3] !in -4096..4095 || p[4] !in -4096..4095 ||
                    p[4]-p[3] !in 10..27 || p[5] !in 1..3 || p[6]!=2 ||
                    (7..27).any { p[it]!=0 })return null
                return ClaimedCairn(p[1],Location(LABEL,p[2],p[3]),p[4]-p[3],p[5],p[6])
            }
        }
    }
    enum class Trader(val label:String,val boards:Int,val specialty:String) {
        WICK("Wick",1,"Lampwright"),IVY("Ivy",2,"Healer"),BRAN("Bran",4,"Builder")
    }
    // This is the same receipt that supplies Storage. Only visible text,
    // never verbs or a revision that could be replayed after the pack closes.
    data class Offer(val trader:Trader?,val label:String,val caption:String)
    data class Stall(val coins:Long,val summary:String,val boards:Int?,val offers:List<Offer>)

    companion object {
        fun read(rt:EidolithNativeRuntime,sid:Long,roots:Boolean,kit:Boolean,
                 home:((IntArray?,IntArray?,IntArray?)->Unit)?=null):NightStores {
            fun frame(id:Int):IntArray? {
                if(!roots && id!=FieldFamily.PAGE) return null
                val p=IntArray(28)
                return if(rt.waterRoad(sid,id,0,RootsPanel.QUERY,p)==0) p else null
            }
            val ore=IntArray(4).takeIf { rt.isActive && rt.worldMineralState(it) }
            val camp=frame(6)
            // Keep the optional short-lived quote separate from map and storage records.
            if(home!=null && camp!=null && camp[0]==RootsPanel.QUERY && camp[7]>0) {
                val loft=if(camp[17]!=0)frame(8) else null
                val dig=if(camp[22]<0 && camp[27]==0)frame(2) else null
                home(camp,loft,dig)
            }
            val market=frame(3)
            // The paused Pack owns a separate receipt. Never borrow a watcher
            // from the last rendered frame or infer one from a stocked loft.
            val stage=if(market!=null && market[27] and 1792==768)
                HomesteadWindow().sample(sid,0L,0L) { out ->
                    rt.waterRoad(sid,HomesteadWindow.PAGE,0,RootsPanel.QUERY,out)==0
                }?.bankStage ?: 0 else 0
            return from(market,camp,if(kit)frame(5) else null,ore,if(kit)frame(4) else null,
                sid,if(sid>0)frame(ClaimedCairn.PAGE) else null,if(sid>0)frame(FieldFamily.PAGE) else null,stage)
        }

        private fun validate(p:IntArray?)=p?.takeIf {
            it.size==28 && it[0]==RootsPanel.QUERY && it[7] in 0..100 && it[8] in 0..999
        }

        fun from(hearth:IntArray?,camp:IntArray?,kit:IntArray?,ore:IntArray?,river:IntArray?=null,
                 session:Long=0L,claim:IntArray?=null,brood:IntArray?=null,bankStage:Int=0):NightStores {
            val carried=mutableListOf<String>()
            val market=mutableListOf<String>()
            val recovery=mutableListOf<String>()
            val cabin=mutableListOf<String>()
            var home:Location?=null
            var pack:Location?=null
            var stall:Stall?=null
            validate(hearth)?.let { p ->
                val coins=(p[12].toLong() shl 32) or (p[11].toLong() and 0xffffffffL)
                carried+="Timber ${p[8]}/999  ·  $coins copper coins"
                val flags=p[27]
                val trade=flags and 1!=0
                val labels=RootsPanel(3,p,IntArray(0),IntArray(0))
                market+=when {
                    OceanLine.watched(p,bankStage) -> "Sedge has your line. Walk home and return at the amber flag."
                    p[7]>0 && flags and 1792==768 -> "Line out  ·  Return to the bank and stand still for the bite."
                    p[7]>0 && p[8]==0 && (3..6).any { p[it]==173 } -> "Fresh catch  ·  Open Market and choose Sell."
                    flags and 8!=0 -> "Stall unavailable"
                    !trade -> "Visit the stall on solid ground to trade."
                    labels.boards==6 -> "In reach  ·  Deliveries leave the bank stock intact."
                    else -> "In reach  ·  ${p[9]} earth pairs  ·  ${p[26]} lamps"
                }
                // Show only services actually offered in this RRT1 snapshot.
                // Earlier worlds neither set these bits nor offer fishing verbs.
                if(trade && p[7]>0 && flags and 128!=0) {
                    val boards=labels.boards
                    market+=if(boards>0)"Lantern House  ·  $boards of 6 boards" else "Home stall"
                    if(boards>=1) {
                        market+="Wick  ·  Lamps for 25 copper, buys two Lumen for 44"
                        market+="Dig  ·  Fire a glass seam with one moss. Look where two layers meet."
                    }
                    if(boards>=2)market+="Ivy  ·  Restore up to 70 life for 20 copper"
                    if(boards>=4)market+="Bran  ·  Sells two earth for 8 copper and pays 120 per log"
                    market+=LanternHouse.next(boards)
                }
                when {
                    flags and 1024!=0 -> market+="A bite on your line"
                    flags and 512!=0 -> market+="Line in the water"
                    flags and 256!=0 -> market+="Fishing shore"
                }
                val boards=labels.boards.takeIf { trade && flags and 8==0 && flags and 128!=0 &&
                    p[7]>0 && it in 0..6 }
                val offers=(6..9).mapNotNull { side ->
                    val verb=labels.verb(side)
                    if(p[7]==0 || !(trade && flags and 8==0 && (verb in 163..167 || verb==176) ||
                        verb in 169..175))return@mapNotNull null
                    val trader=when(verb) {
                        164,176 -> Trader.WICK
                        172 -> Trader.IVY
                        163,165,166 -> Trader.BRAN
                        else -> null
                    }?.takeIf { boards!=null && boards>=it.boards }
                    val label=labels.label(side)
                    if(label.isBlank())return@mapNotNull null
                    val name=when(verb) {
                        163 -> "Sell one log"
                        164 -> "Buy a lamp"
                        165 -> "Buy two soil"
                        166 -> "Sell all ${p[8]} logs"
                        167 -> "Buy a log"
                        176 -> "Sell two Lumen"
                        else -> ""
                    }
                    Offer(trader,label,if(name.isBlank())label else name+"   "+label.substringAfter(' '))
                }
                stall=Stall(coins,market.first(),boards,offers)
                if(offers.isNotEmpty()) market+=offers.joinToString("\n") { it.label }
                if(p[13]==0) recovery+="No lost packs."
                if(p[13] in 1..1024) {
                    pack=Location("Pack",p[21],p[22])
                    val coinsText=if(p[24]==Int.MAX_VALUE) "${p[24]}+" else p[24].toString()
                    recovery+="${p[13]} lost  ·  nearest at ${p[21]}, ${p[22]}"
                    recovery+="${p[23]} timber  ·  ${p[25]} tiles  ·  $coinsText copper"
                    recovery+=when {
                        p[7]==0 -> "Return to the field first."
                        flags and 2==0 -> "Go to the pack, then open Market."
                        (3..6).any { p[it]==162 } -> "Market offers Recover or Coins."
                        (3..6).any { p[it]==161 } -> "Use Recover in Market."
                        else -> "Check your capacity before recovery."
                    }
                    if(flags and 32!=0) recovery+="Lost pack limit reached."
                }
            }
            if(ore!=null && ore.size==4 && ore.all { it>=0 })
                carried+="Flint ${ore[1]}  ·  Copper ore ${ore[2]}  ·  Iron ${ore[3]}"
            validate(kit)?.takeIf { it[27]==25 || it[27]==KIT_LAST }?.let { p ->
                val s=p[9]
                carried+="Silver ${s ushr 24}  ·  Slag ${s ushr 16 and 255}  ·  Crystal ${s ushr 8 and 255}  ·  Amber ${s and 255}"
                carried+="Arrows  ·  Wood ${p[18]}/60  ·  Stone ${p[19]}/60  ·  Iron ${p[20]}/60"
                if(p[16] and (1 shl 11)!=0) carried+="Field bench packed"
                if(p[16] and (1 shl 19)!=0) carried+="Forge packed"
            }
            validate(camp)?.takeIf { it[17] in 0..3 }?.let { p ->
                // Camp reports the support row. The marker sits one tile above it.
                val label=when(p[17]) { 0->"Spawn"; 3->"Repair home"; else->"Home" }
                val at=Location(label,p[18],p[19]-1)
                home=at
                cabin+="$label  ·  ${at.x}, ${at.y}"
                // An unaffordable cabin still carries a quote on a guest landing.
                val meal=RootsPanel.thirdBowl(p)
                cabin+=when {
                    p[17]==1 && validate(hearth)?.let { it[7]>0 && it[27] and 129==129 }==true ->
                        "At home  ·  Open Market, then Loft, to house workers."
                    p[17]==1 -> "At home"
                    p[27]==1 -> "Cabin ready here"
                    meal!=null -> "Third bowl  ·  $meal"
                    p[22]>=0 && p[23]>=0 -> "Cabin here  ·  ${p[22]} timber + ${p[23]} earth"
                    p[21]!=0 -> "Under cover"
                    else -> "No cabin here"
                }
            }
            val tools=ore?.takeIf { it.size==4 && it[0] in 0..2 && it.all { value -> value>=0 } }
            val pattern=validate(kit)?.takeIf { it[27]==25 || it[27]==KIT_LAST }
            val assay=pattern?.get(9)
            val upgraded=validate(river)?.takeIf { tools!=null && it[22]==tools[1] && it[23]==tools[0] }?.let {
                // Another action such as fitting a grate can occupy this
                // slot. Only the visible River offer counts as ready.
                when(it[5]) {
                    204 -> RiverOffer.FLINT
                    205 -> RiverOffer.COPPER
                    else -> RiverOffer.NONE
                }
            }
            val held=Carried(validate(hearth)?.get(8) ?: pattern?.get(8),tools?.get(0),
                tools?.get(1),tools?.get(2),tools?.get(3),assay?.ushr(24),
                assay?.let { it ushr 16 and 255 },assay?.let { it ushr 8 and 255 },
                assay?.let { it and 255 },upgraded)
            val grazers=if(session<=0 || brood==null)null else FieldFamily.read(brood)?.let {
                if(brood[2]>=5 && it.nest==null)null else Grazers(localSpecies(it.kind),it.nest)
            }
            return NightStores(carried,market,recovery,cabin,home,pack,stall,held,session,
                if(session>0)ClaimedCairn.read(claim) else null,grazers)
        }
    }
}
