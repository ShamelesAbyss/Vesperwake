// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** A review is for this exact snapshot, including quantities omitted from the
 * ordinary Market panel. The worker still submits the original revision and
 * verb to Rust using the session which opened the desk. */
internal class MarketOrder(private val receipt:MarketBook,val verb:Int) {
    val revision=receipt.revision
    fun matches(page:IntArray,quote:IntArray?)=receipt.offered(verb) && receipt.matches(page,quote)
}

internal enum class MarketShelf(val title:String) { BUY("Buy"), SELL("Sell"), SERVICES("Services") }
internal enum class MarketKeeper(val label:String,val trade:String) {
    BANK("Bank keeper","River market"), HOME("House keeper","Home stall"),
    WICK("Wick","Lampwright"), IVY("Ivy","Healer"), BRAN("Bran","Builder")
}

/** The catalogue explains missing capacity and resources. Only an actual
 * verb in words 3..6 authorizes the review button, never a computed price. */
internal class MarketBook private constructor(private val p:IntArray,private val q:IntArray,stage:Int) {
    val revision=p[1]
    val balance=(p[12].toLong() shl 32) or (p[11].toLong() and 0xffffffffL)
    val life=p[7]
    val timber=p[8]
    private val fresh=timber==0 && offered(173)
    private val flags=p[27]
    private val home=flags and 128!=0
    private val boards=if(home)(flags ushr 22) and 7 else 0
    val keeper=if(home)MarketKeeper.HOME else MarketKeeper.BANK
    val location=when {
        life==0 -> "The expedition has fallen."
        OceanLine.watched(p,stage) ->
            "Sedge has the line. Close Market and walk home. Come back for the amber flag."
        flags and 1792==768 && OceanLine.shaded(p) && flags and 2048!=0 ->
            "Shade adds 3s to reel. Close Market and stay on this bank."
        flags and 768==768 && flags and 1024==0 ->
            "Line out  ·  Close Market and stay on this bank for the bite."
        fresh && offered(170) -> "Fishing bank  ·  Sell here or reel in Services"
        fresh -> "Fishing bank  ·  Fresh catch ready to sell"
        flags and 1792==1792 -> when {
            offered(173) -> if(offered(170))"Bite  ·  Sell the catch or reel in Services" else "Bite  ·  Cooked fish ready to sell"
            offered(171) -> "Bite  ·  Cook supper in Services"
            else -> "Bite  ·  Check the catch in Services"
        }
        offered(169) && OceanLine.shaded(p) -> "Shaded bank  ·  Cast a line in Services"
        offered(169) -> "Fishing bank  ·  Cast a line in Services"
        flags and 8!=0 -> "No safe place for the stall."
        flags and 1==0 -> "Stand on solid ground near the stall at "+p[19]+", "+p[20]+"."
        boards==6 -> "Lantern House  ·  Deliveries in stock"
        home -> "Lantern House  ·  $boards of 6 boards"
        else -> "In stock  ·  "+p[26]+" lamps  ·  "+p[9]+" soil pairs"
    }
    val inventory="$timber/"+q[4]+" timber  ·  "+q[5]+"/"+q[3]+" Lumen  ·  "+q[6]+"/"+q[3]+" earth"

    fun matches(page:IntArray,quote:IntArray?)=p.contentEquals(page) && q.contentEquals(quote)
    fun offered(v:Int)=v in 160..176 && (3..6).any { p[it]==v }
    fun order(v:Int)=if(offered(v))MarketOrder(this,v) else null
    fun denomination(index:Int)=p[15+index]
    fun price(v:Int)=q[v-149].toLong()
    fun trader(v:Int)=when {
        (v==164 || v==176) && boards>=1 -> MarketKeeper.WICK
        v==172 && boards>=2 -> MarketKeeper.IVY
        (v==163 || v==165 || v==166) && boards>=4 -> MarketKeeper.BRAN
        else -> keeper
    }

    fun entries(shelf:MarketShelf):List<Int> = when {
        life==0 -> if(shelf==MarketShelf.SERVICES)listOf(160,168).filter(::offered) else emptyList()
        shelf==MarketShelf.BUY -> listOf(164,165,167)
        shelf==MarketShelf.SELL -> buildList {
            if(fresh)add(173)
            add(if(offered(166) && !offered(163))166 else 163)
            if(boards>0 || offered(176))add(176)
            if(!fresh && offered(173))add(173)
        }
        else -> listOf(172,161,162,169,170,171,174,175).filter { offered(it) || it==172 && home }
    }
    val shelves=MarketShelf.entries.filter { entries(it).isNotEmpty() }
    val first=shelves.firstOrNull { tab ->
        entries(tab).any { offered(it) || it==163 && offered(166) }
    } ?: shelves.firstOrNull()

    fun title(v:Int)=when(v) {
        160 -> "Return to the trail"
        161 -> "Recover pack"
        162 -> "Recover coins"
        163 -> "Timber  ·  1 log"
        164 -> "Lamp  ·  1 Lumen"
        165 -> "Soil  ·  2 earth"
        166 -> "Timber  ·  All $timber logs"
        167 -> "Spare timber  ·  1 log"
        168 -> "New surveyor"
        169 -> if(GlassfinCatch.offered(p))"Cast for Glassfin" else "Cast line"
        170 -> if(GlassfinCatch.ready(p))"Reel  ·  1 Lumen + 1 flint" else "Reel in  ·  1 Lumen"
        171 -> "Cook supper"
        172 -> "Healing"
        173 -> if(fresh)"Fresh catch  ·  1 fish" else "Cooked fish  ·  1 catch"
        174 -> "Net shoal  ·  2 Lumen"
        175 -> if(OceanLine.pearl(p))"Dredge  ·  2 copper ore" else "Dredge  ·  1 copper ore"
        176 -> "Glass order  ·  2 Lumen"
        else -> error("Unknown market item")
    }

    fun description(v:Int)=when(v) {
        160 -> "Return at full life. Lost supplies stay in their packs."
        161 -> "Take the coins and supplies that fit. The rest stay in the pack."
        162 -> "Take only the coins that fit. Leave supplies in the pack."
        163,166 -> "Trade building timber for coins. Keep enough for your next wall."
        164 -> "A Lumen block casts light when placed in the world."
        165 -> "Two earth blocks for roofs, paths and building."
        167 -> "An emergency log for travellers carrying no timber."
        168 -> "Continue with a new surveyor. The fallen Hero remains retired."
        169 -> if(GlassfinCatch.offered(p))
            "Stand in the wash. Keep the lining in place and wait for the lure to turn gold. The catch costs one moss."
        else if(OceanLine.beacon(flags))
            "Follow the green line. On a late bite, one moss buys a haul. Leave room for two copper ore and watch for a crab in deep water."
        else if(OceanLine.shaded(p))
            (if(OceanLine.lantern(flags))"Fish bite in half the time. " else "")+
                "Your tree gives you 3 extra seconds to reel in a bite. Pay one moss on the catch."
        else if(OceanLine.lantern(flags))
            "Lantern Supper · Fish bite in half the time. Pay one moss only when you take the catch."
        else "Cast from the bank. Spend one moss only when you take the catch."
        170 -> when {
            GlassfinCatch.ready(p) -> "The scale has opened. Spend one moss for one Lumen and one flint."
            GlassfinCatch.active(p) -> "One moss buys one Lumen. Close Market and wait for gold to take a flint as well."
            else -> "Spend one moss to draw lamp oil from this catch."
        }
        171 -> "Spend one moss and one timber to restore "+q[10]+" life."
        172 -> "Recover "+q[9]+" life here at home."
        173 -> if(fresh)"Spend one moss to sell the catch fresh. No timber needed."
            else "Spend one moss and one timber to cook and sell the catch."
        174 -> "Spend one moss to net a bright shoal before the bite fades."
        175 -> when {
            OceanLine.pearl(p) -> "The Brineglass crab has raised its pearl. Spend one moss for two copper ore in the beacon light."
            OceanLine.crab(p) -> "Spend one moss for one copper ore now. For two, close Market and wait for the crab to lift its pearl."
            OceanLine.beacon(flags) -> "Spend one moss to dredge copper ore. The pearl beacon supplies the light."
            else -> "Spend one moss and one Lumen to dredge copper ore."
        }
        176 -> "Wick buys a pair of Lumen for the bank."
        else -> error("Unknown market item")
    }

    fun stock(v:Int):String {
        val lamp="Lumen "+q[5]+"/"+q[3]
        val wood="Timber $timber/"+q[4]
        val bait="Moss "+q[7]
        return when(v) {
            161,162 -> {
                val coins=if(p[24]==Int.MAX_VALUE)"2147483647+" else p[24].toString()
                "Pack  ·  $coins copper  ·  "+p[23]+" timber  ·  "+p[25]+" blocks"
            }
            163,166,167 -> wood
            164,176 -> lamp
            165 -> "Earth "+q[6]+"/"+q[3]
            169 -> bait
            170,174 -> "$bait  ·  $lamp"
            171,173 -> if(v==173 && fresh)bait else "$bait  ·  $wood  ·  Life $life/100"
            175 -> "$bait  ·  "+(if(OceanLine.beacon(flags))"Beacon lit" else lamp)+"  ·  Copper ore "+q[8]+"/"+q[3]
            else -> "Life $life/100"
        }
    }

    fun unavailable(v:Int):String?=when {
        offered(v) -> null
        flags and 1==0 -> "Stall out of reach"
        v==164 && p[14]==0 -> "Lumen stack full"
        v==165 && p[10]<2 -> "Make room for 2 earth"
        v==164 && boards<6 && p[26]==0 -> "Lamps sold out"
        v==165 && boards<6 && p[9]==0 -> "Soil sold out"
        v==167 && timber>0 -> "Only when out of timber"
        v==163 && timber==0 -> "Bring a log"
        v==166 && timber<2 -> "Bring at least 2 logs"
        v==176 && q[5]<2 -> "Bring 2 Lumen"
        v==172 && life==100 -> "Already at full life"
        balance+price(v)<0 -> "Need "+(-price(v)-balance)+" more copper"
        else -> "Not offered right now"
    }

    companion object {
        // p3 is the offered action receipt. p113 is read-only detail from
        // the very same native revision, including the resident's live tariff.
        fun read(page:IntArray,quote:IntArray?,stage:Int=0):MarketBook? {
            if(page.size!=28 || quote==null || quote.size!=28)return null
            val p=page.copyOf()
            val q=quote.copyOf()
            if(p[0]!=0x52525431 || p[1]<0 || p[2] !in 0..1 || (0..2).any { p[it]!=q[it] } ||
                p[7] !in 0..100 || p[8] !in 0..q[4] || p[9]<0 || p[26]<0 ||
                q[3]<=0 || q[4]<=0 || (5..8).any { q[it] !in 0..q[3] } ||
                p[14]!=q[3]-q[5] || p[10]!=q[3]-q[6] || (9..10).any { q[it] !in 0..100-p[7] } ||
                p[15]<0 || (16..18).any { p[it] !in 0..99 })return null
            if(OceanLine.tagged(p[27]) && (!OceanLine.crab(p) || q[7]==0 || q[3]-q[8]<2))return null
            val book=MarketBook(p,q,stage)
            if((15..18).fold(0L){ n,i -> n*100+p[i] }!=book.balance)return null
            // Inactive catalogues keep the original cooked tariff. Never
            // infer a sale from it or let a stale wood quote change the cost.
            if(book.offered(173) && (book.life==0 || q[7]==0 ||
                book.price(173)!=RootsPanel.catchCopper(book.timber).toLong()))return null
            for(v in 160..176) {
                val price=book.price(v)
                when(v) {
                    163,173,176 -> if(price<=0)return null
                    166 -> if(price<0 || price==0L && book.timber>0)return null
                    164,165,167,172 -> if(price>=0)return null
                    else -> if(price!=0L)return null
                }
            }
            if((3..6).any { p[it]!=0 && (p[it] !in 160..176 || book.balance+book.price(p[it])<0) })return null
            return book
        }
    }
}
