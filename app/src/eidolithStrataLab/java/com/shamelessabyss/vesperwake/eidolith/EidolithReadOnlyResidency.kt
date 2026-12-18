// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

/** Owner-Looper-only cache of existing immutable imports. No buffer is rewritten, recycled or refunded. */
internal class EidolithReadOnlyResidency<T:Any>(private val limit:Int) {
    init { require(limit in 1..8) }
    private val entries=ArrayList<T>(limit)
    private var active:Any?=null
    private var domain:Any?=null

    fun begin(scope:Any,worldDomain:Any?) {
        check(active==null)
        if(worldDomain==null || worldDomain!==domain) entries.clear()
        domain=worldDomain
        active=scope
    }
    fun retire(scope:Any) {
        if(active!==scope) return
        active=null
        // Without a stable trusted world/atlas domain, keep the old full invalidation behavior.
        if(domain==null) entries.clear()
    }
    fun purge() { entries.clear(); domain=null }
    fun current(scope:Any):List<T> = if(active===scope) entries else emptyList()
    fun remove(scope:Any,matches:(T)->Boolean):Boolean =
        if(active===scope) entries.removeAll(matches) else false
    fun add(scope:Any,value:T,matches:(T)->Boolean):Boolean {
        if(active!==scope) return false
        entries.removeAll(matches)
        if(entries.size==limit) entries.removeAt(0)
        entries.add(value)
        return true
    }
}
