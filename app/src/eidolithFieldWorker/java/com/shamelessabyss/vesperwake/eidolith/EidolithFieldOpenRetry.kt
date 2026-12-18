// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

/** Worker-only budget for transient admission contention, never device quarantine. */
internal class EidolithFieldOpenRetry {
    private var scope:Any?=null
    private var startedAt=0L
    private var busyCount=0
    fun reset() { scope=null; busyCount=0 }

    private fun withinBudget(nowMs:Long):Boolean =
        nowMs>=startedAt && nowMs-startedAt<650L && busyCount<55

    fun mayAttempt(candidate:Any,nowMs:Long):Boolean =
        scope!==candidate || withinBudget(nowMs)

    fun defer(candidate:Any,current:Any?,nowMs:Long):Boolean {
        if(candidate!==current) return false
        if(scope!==candidate) {
            scope=candidate
            startedAt=nowMs
            busyCount=0
        }
        busyCount++
        return withinBudget(nowMs)
    }
}
