// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

fun main() {
    val gate=EidolithChunkAdmission<String>(2,100,2)
    val world=Any()
    val atlas=Any()
    val original=IntArray(64) { if(it==0) -1 else it }
    val reused=original.copyOf()
    check(gate.request(-5,original)==null)
    gate.activate(world,atlas,5)
    val a=checkNotNull(gate.request(-5,reused))
    val b=checkNotNull(gate.request(2,original))
    check(gate.request(4,original)==null && gate.request(-5,original)==null)
    reused[1]=239 // de-camouflaged ore or changed topology
    val stable=IntArray(64)
    a.copyDescriptorInto(stable)
    check(stable.contentEquals(original) && !a.matches(reused))
    check(!gate.publish(a,"stale art",reused,36))
    check(!gate.publish(a,"duplicate stale art",original,36))
    check(gate.lookup(-5,reused)==null) // exact Canvas fallback
    val afterEdit=checkNotNull(gate.request(-5,reused))
    check(gate.publish(afterEdit,"new exact sprite",reused,36))
    check(gate.lookup(-5,original)==null)
    repeat(17) { check(gate.lookup(-5,reused)=="new exact sprite") } // Camera is never part of this key.
    val old=checkNotNull(gate.request(3,original))
    gate.activate(world,atlas,6)
    check(gate.lookup(-5,reused)==null && gate.request(4,original)==null)
    check(!gate.publish(b,"stale fold",original,60))
    val fresh=checkNotNull(gate.request(2,original))
    check(!gate.publish(old,null,null) && gate.publish(fresh,"fresh",original,60))
    val newer=checkNotNull(gate.request(4,original))
    check(gate.publish(newer,"newer",original,45))
    check(gate.lookup(2,original)==null && gate.lookup(4,original)=="newer")
    gate.activate(world,Any(),6)
    check(gate.lookup(4,original)==null)
    val retiring=checkNotNull(gate.request(4,original))
    gate.invalidate()
    check(!gate.publish(retiring,"late detach",original,30))
    println("EIDOLITH_CHUNK_ADMISSION_PASS: exact sprite IDs, pan reuse, bounded leases, stale edits and folds rejected")
}
