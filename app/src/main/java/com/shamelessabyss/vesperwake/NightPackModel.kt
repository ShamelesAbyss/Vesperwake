// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.Tile

/** Measured in density-independent pixels, with the font multiplier applied
 * only to readable widths. Even at 200% text the grid can become one column. */
internal data class PackGeometry(
    val split:Boolean,val compact:Boolean,val columns:Int,val slots:Int,
    val stackActions:Boolean,val stackPortrait:Boolean
) {
    companion object {
        fun forPanel(width:Int,height:Int,font:Float):PackGeometry {
            val size=font.takeIf { it.isFinite() }?.coerceIn(1f,3f) ?: 1f
            val split=width>=540*size
            val compact=height<348*size || width<414*size
            val usable=(width-32).coerceAtLeast(1)
            val list=NightPackLayout.listWidth(usable,split)
            val hero=if(split) usable*.41f else usable.toFloat()
            return PackGeometry(split,compact,(list/(80*size)).toInt().coerceIn(1,6),
                (hero/(79*size)).toInt().coerceIn(1,3),
                usable<320*size,hero<94+124*size)
        }
    }
}

/** Filtering never invents an item from another save's worn bit or from
 * a station pattern. A slot always uses the current paused Kit page. */
internal enum class NightGearFilter(val label:String) {
    ALL("All gear"),CARRIED("Carried"),WORN("Worn");
    fun accepts(book:NightEquipment,row:KitListing,slot:WornSlot?):Boolean {
        val actual=book.fitSlot(row) ?: return false
        if(slot!=null && slot!=actual) return false
        return when(this) {
            ALL -> true
            CARRIED -> row.packed
            WORN -> book.equipped(row)
        }
    }
}

/** A shortcut to the existing Press stone recipe, capped by both the goal's
 * missing ingredient and the Workshop's current batch limit. No automatic
 * follow-up craft. Completing the selection still requires Review and Make. */
internal class NightPress private constructor(
    val recipe:BackpackCatalog.Formula,val missing:Int,val amount:Int,
    val spend:Int,val shortEarth:Int
) {
    companion object {
        fun forGoal(stock:BackpackCatalog.Snapshot,goal:BackpackCatalog.Formula):NightPress? {
            if(stock.recipes.none { it===goal } || goal.status!=BackpackCatalog.Status.NEEDS_INGREDIENTS)
                return null
            val missing=goal.ingredients.singleOrNull { it.tile==Tile.STONE }?.missing ?: return null
            if(missing<=0) return null
            val press=stock.formula(BackpackCatalog.Plan.PRESS_STONE.key) ?: return null
            if(press.outputTile!=Tile.STONE || press.outputQuantity!=1) return null
            val earth=press.ingredients.singleOrNull()?.takeIf { it.tile==Tile.EARTH } ?: return null
            val available=if(press.status==BackpackCatalog.Status.READY) press.maxBatch else 0
            val amount=minOf(missing,available)
            return NightPress(press,missing,amount,amount*earth.required,
                (missing*earth.required-earth.held).coerceAtLeast(0))
        }
    }
}

/** A preference contains only known card keys. Hidden or absent keys cannot
 * become items, provide contents, spend resources, or transfer across saves. */
internal class NightArrangement(encoded:String?) {
    private val order=mutableListOf<String>()
    init {
        encoded?.takeIf { it.length<=384 }?.split('|')?.forEach {
            if(valid(it) && it !in order) order.add(it)
        }
    }
    private fun valid(key:String):Boolean {
        if(key in MATERIALS) return true
        if(!key.startsWith("kit.")) return false
        val id=key.substring(4).toIntOrNull() ?: return false
        return id in 1..KIT_LAST && key=="kit.$id"
    }
    fun rank(key:String)=order.indexOf(key).takeIf { it>=0 } ?: Int.MAX_VALUE
    fun encode()=order.joinToString("|")

    /** The supplied order is the actual displayed subset (possibly filtered).
     * Swapping two cards never drops a hidden favorite or duplicates a stack. */
    fun swap(a:String,b:String,visible:List<String>):Boolean {
        if(a==b || a !in visible || b !in visible || visible.size>KIT_LAST+MATERIALS.size ||
            visible.distinct().size!=visible.size || !visible.all(::valid)) return false
        val moved=visible.map { key -> when(key) { a->b; b->a; else->key } }.iterator()
        for(i in order.indices) if(order[i] in visible) order[i]=moved.next()
        while(moved.hasNext()) order.add(moved.next())
        return true
    }
    companion object {
        private val MATERIALS=setOf("stock.AIR","stock.MOSS","stock.EARTH","stock.STONE","stock.LUMEN")
    }
}

/** Reuse the Workshop's immutable formula and exact gross/net quote. Only an
 * explicit confirmation of the *current* preview may reach requestCraft(). */
internal class NightBatch private constructor(val formula:BackpackCatalog.Formula) {
    class Confirmation internal constructor(val plan:BackpackCatalog.Plan,val amount:Int)
    val max=formula.maxBatch
    var amount=1
        private set
    private var pending:Confirmation?=null
    private var finished=false

    fun set(value:Int):Boolean {
        if(finished || value !in 1..max || value==amount) return false
        pending=null
        amount=value
        return true
    }
    fun details():String {
        if(formula.outputTile==null) return formula.ingredients.joinToString("  ·  ") {
            "${it.required} ${it.tile.name.lowercase()}"
        }
        val quote=workshopBatchQuote(formula,amount)
        return "${quote.spend}\n${quote.output}"
    }
    fun review():Confirmation? {
        if(finished) return null
        return Confirmation(formula.plan,amount).also { pending=it }
    }
    fun cancel() { pending=null }
    fun take(token:Confirmation):Boolean {
        if(pending!==token || finished || token.plan!=formula.plan || token.amount!=amount) return false
        pending=null
        finished=true
        return true
    }

    companion object {
        fun from(formula:BackpackCatalog.Formula?,initial:Int=1):NightBatch? {
            if(formula==null || formula.status!=BackpackCatalog.Status.READY ||
                formula.maxBatch !in 1..Sandbox.MAX_EDITS) return null
            if(formula.outputTool!=null && formula.maxBatch!=1) return null
            if(initial !in 1..formula.maxBatch) return null
            return NightBatch(formula).apply { amount=initial }
        }
    }
}
