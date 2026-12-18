// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

fun main() {
    val original=EidolithPendingReport()
    val snapshot=ByteArray(16_384) { it.toByte() }
    original.start(5401,snapshot)
    snapshot.fill(0)
    check(runCatching { original.start(5402,snapshot) }.isFailure)
    val second=checkNotNull(original.transfer())
    original.clear()
    check(original.take(5401)==null && original.transfer()==null)
    val restored=checkNotNull(second.transfer())
    check(restored.take(7400)==null && restored.take(5402)==null && restored.waiting)
    check(restored.take(5401)!!.contentEquals(ByteArray(16_384) { it.toByte() }))
    check(restored.take(5401)==null && !restored.waiting)
    restored.start(5402,byteArrayOf(8))
    restored.clear()
    check(restored.transfer()==null)
    restored.start(7399,byteArrayOf(9))
    check(restored.take(5402)==null && restored.take(7399)!!.single()==9.toByte())
    check(runCatching { restored.start(7400,snapshot) }.isFailure)
    check(runCatching { restored.start(5403,ByteArray(16_385)) }.isFailure)
    println("PASS exact report transfer, stale callbacks, duplicate delivery, cancellation and bounds")
}
