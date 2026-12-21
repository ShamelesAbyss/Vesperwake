// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Three local browsing preferences. No quantities, item instances, world or command IDs. */
internal class NightLinks(saved:String?) {
    private val slots=MutableList(3) { "" }
    private val keyPattern=Regex("(stock|kit|plan)\\.[A-Za-z0-9_-]{1,48}")
    val any get()=slots.any { it.isNotEmpty() }
    operator fun get(position:Int)=slots.getOrNull(position)?.takeIf { it.isNotEmpty() }

    init {
        val keys=saved?.takeIf { it.length<=168 }?.split('|').orEmpty()
        if(keys.size==slots.size) {
            for((index,key) in keys.withIndex()) if(keyPattern.matches(key) && key !in slots) slots[index]=key
        }
    }

    fun encode()=slots.joinToString("|")

    /** A moved shortcut swaps positions. A new shortcut replaces only the indicated link. */
    fun assign(position:Int,key:String):Boolean {
        if(position !in slots.indices || !keyPattern.matches(key)) return false
        val previous=slots.indexOf(key)
        if(previous>=0) slots[previous]=slots[position]
        slots[position]=key
        return true
    }
    fun clear(position:Int) {
        if(position in slots.indices) slots[position]=""
    }
}
