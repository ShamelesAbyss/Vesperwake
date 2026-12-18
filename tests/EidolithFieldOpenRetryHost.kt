// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith
fun main() {
    val p=EidolithFieldOpenRetry()
    val old=Any();val next=Any()
    check(p.mayAttempt(old,100)); check(p.defer(old,old,100))
    check(p.mayAttempt(old,749));check(!p.mayAttempt(old,750))
    check(!p.defer(old,next,101));check(!p.defer(old,null,102))
    check(p.mayAttempt(next,750));check(p.defer(next,next,750))
    check(!p.mayAttempt(next,749));check(p.mayAttempt(next,751))
    repeat(53){ check(p.defer(next,next,752)) }
    check(!p.defer(next,next,752));check(!p.mayAttempt(next,753))
    p.reset();check(p.mayAttempt(next,760))
    println("EIDOLITH_FIELD_OPEN_RETRY_HOST_PASS: scope withdrawal/replace, clock bound, attempt bound")
}
