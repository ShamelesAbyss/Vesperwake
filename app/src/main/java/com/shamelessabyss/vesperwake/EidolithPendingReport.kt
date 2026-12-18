// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Main-thread, memory-only picker state. Never holds an Activity, callback or URI. */
internal class EidolithPendingReport {
    private var request:Pair<Int,ByteArray>?=null
    val waiting get()=request!=null

    fun start(code:Int,report:ByteArray) {
        check(!waiting)
        require(code in 5401..7399 && report.size in 1..16_384)
        request=code to report.copyOf()
    }

    fun take(code:Int):ByteArray? {
        val current=request ?: return null
        if(code!=current.first) return null
        request=null
        return current.second
    }

    /** Move the one outstanding request. The departing owner can no longer consume it. */
    fun transfer():EidolithPendingReport? {
        val current=request ?: return null
        request=null
        return EidolithPendingReport().also { it.request=current }
    }

    fun clear() { request=null }
}
