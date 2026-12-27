// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.content.SharedPreferences

/** Device-wide plan shelf. Neither the key nor the payload refers to a world,
 * Hero or inventory. A damaged or newer slot is left untouched on writes. */
internal class BuildPatternStore(private val data:SharedPreferences) {
    constructor(context:Context):this(context.getSharedPreferences("vesper_blueprints_v1",Context.MODE_PRIVATE))

    private fun plans(all:Map<String,*>)=keys.mapNotNull { key ->
        (all[key] as? String)?.let { BuildPattern.parse(it) }
    }

    fun list():List<BuildPattern> = synchronized(lock) {
        plans(data.all).sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }

    /** Never evict a design or overwrite the player's copy on import. */
    fun save(pattern:BuildPattern):Boolean = synchronized(lock) {
        val all=data.all
        val free=keys.firstOrNull { it !in all } ?: return@synchronized false
        if(plans(all).any { it.name.equals(pattern.name,ignoreCase=true) })return@synchronized false
        replace(free,null,pattern.share())
    }

    fun remove(pattern:BuildPattern):Boolean = synchronized(lock) {
        val all=data.all
        val code=pattern.share()
        // A confirmation for an old row must not delete a new plan of the same name.
        val key=keys.firstOrNull { all[it]==code } ?: return@synchronized false
        replace(key,code,null)
    }

    private fun replace(key:String,old:String?,new:String?):Boolean {
        fun edit(value:String?)=data.edit().apply {
            if(value==null)remove(key) else putString(key,value)
        }
        if(edit(new).commit())return true
        // SharedPreferences publishes changes to memory before disk writes.
        // Keep a failed copy or deletion from appearing successful this session.
        edit(old).apply()
        return false
    }

    companion object {
        const val LIMIT=32
        private val keys=List(LIMIT) { "plan_$it" }
        private val lock=Any()
    }
}
