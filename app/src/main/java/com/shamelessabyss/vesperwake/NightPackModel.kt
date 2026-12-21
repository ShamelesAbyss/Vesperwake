// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.Sandbox

/** Measured in density-independent pixels, with the font multiplier applied
 * only to readable widths. Even at 200% text the grid can become one column. */
internal data class PackGeometry(
    val split:Boolean,val compact:Boolean,val columns:Int,val slots:Int,
    val menuOnly:Boolean,val stackActions:Boolean,val stackPortrait:Boolean
) {
    companion object {
        fun forPanel(width:Int,height:Int,font:Float):PackGeometry {
            val size=font.takeIf { it.isFinite() }?.coerceIn(1f,3f) ?: 1f
            val split=width>=540*size
            val compact=height<348*size || width<414*size
            val usable=(width-32).coerceAtLeast(1)
            val list=if(split) usable*.56f else usable.toFloat()
            val hero=if(split) usable*.41f else usable.toFloat()
            // A compact rail still needs space beside More and Close. At
            // extreme widths the two controls alone share that row equally.
            val menuOnly=compact && usable<260*size
            return PackGeometry(split,compact,(list/(80*size)).toInt().coerceIn(1,6),
                (hero/(79*size)).toInt().coerceIn(1,3),menuOnly,
                usable<320*size,hero<94+124*size)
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
        return id in 1..25 && key=="kit.$id"
    }
    fun rank(key:String)=order.indexOf(key).takeIf { it>=0 } ?: Int.MAX_VALUE
    fun encode()=order.joinToString("|")

    /** The supplied order is the actual displayed subset (possibly filtered).
     * Swapping two cards never drops a hidden favorite or duplicates a stack. */
    fun swap(a:String,b:String,visible:List<String>):Boolean {
        if(a==b || a !in visible || b !in visible || visible.size>30 ||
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
        fun from(formula:BackpackCatalog.Formula?):NightBatch? {
            if(formula==null || formula.status!=BackpackCatalog.Status.READY ||
                formula.maxBatch !in 1..Sandbox.MAX_EDITS) return null
            if(formula.outputTool!=null && formula.maxBatch!=1) return null
            return NightBatch(formula)
        }
    }
}
