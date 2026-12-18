// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import java.nio.ByteBuffer
import java.nio.ByteOrder

fun main() {
    val bytes=384*360*4
    fun direct()=ByteBuffer.allocateDirect(bytes).apply { putInt(0,0x01020304) }
        .asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN)
    var owner=1
    var work=1
    var packs=0
    var opens=0
    val bank=EidolithFieldBank(bytes) {
        packs++
        owner++ // A new viewport arrives while the first atlas is being packed.
        direct()
    }
    fun attempt(scope:Int,request:Int)=bank.openIfCurrent({ owner==scope && work==request }) {
        opens++
        if(opens==1) -7L else opens.toLong()
    }
    check(attempt(0,1)==null && packs==0)
    check(attempt(1,1)==null && packs==1 && opens==0)
    check(attempt(2,1)==-7L)
    work++
    check(attempt(2,1)==null)
    check(attempt(2,2)==2L && packs==1)
    bank.view().position(128)
    check(bank.view().let { it.isReadOnly && it.isDirect && it.remaining()==bytes && it.int==0x04030201 })
    owner++
    check(attempt(3,2)==3L && packs==1)
    bank.retire()
    bank.retire()
    check(runCatching { bank.view() }.isFailure)
    check(attempt(3,2)==null && packs==1 && opens==3)
    val heap=ByteBuffer.allocate(bytes).asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN)
    val writable=ByteBuffer.allocateDirect(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val oversized=ByteBuffer.allocateDirect(bytes+1).asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN).apply { limit(bytes) }
    for(bad in listOf(heap,writable,oversized,direct().apply { limit(bytes-1) },
                       direct().apply { position(1) },direct().order(ByteOrder.BIG_ENDIAN))) {
        val invalid=EidolithFieldBank(bytes) { bad }
        check(runCatching { invalid.openIfCurrent({true}) { ++opens; 1L } }.isFailure)
        check(opens==3)
    }
    println("PASS stale packing, busy retry, edit, viewport reuse, terminal retirement and invalid buffers")
}
