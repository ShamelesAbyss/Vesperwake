// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One immutable art epoch on the JNI worker. Never retains a scope or work item. */
internal class EidolithFieldBank(private val byteCount:Int, private val prepare:()->ByteBuffer) {
    private var pixels:ByteBuffer?=null
    private var retired=false

    // Packing the atlas can span a focus loss, edit or fold. Do it before acquiring
    // the exclusive native token and check the exact work again after packing.
    inline fun openIfCurrent(current:()->Boolean,open:()->Long):Long? {
        if(retired || !current()) return null
        if(pixels==null) {
            val bytes=prepare()
            check(bytes.isDirect && bytes.isReadOnly && bytes.order()==ByteOrder.LITTLE_ENDIAN &&
                bytes.position()==0 && bytes.limit()==byteCount && bytes.capacity()==byteCount)
            pixels=bytes
        }
        return if(current()) open() else null
    }

    fun view():ByteBuffer=checkNotNull(pixels).asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN)

    // Only for a terminal endpoint. An ordinary viewport retirement reuses the bank.
    fun retire() {
        retired=true
        pixels=null
    }
}
