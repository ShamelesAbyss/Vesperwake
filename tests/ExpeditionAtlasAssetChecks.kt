// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.nio.ByteOrder
import java.nio.ReadOnlyBufferException
import java.io.File

// Compile with the app source, an Android API stub and the regular Kotlin runtime; no device required.
fun main(args: Array<String>) {
    val packed=File(args.single()).readBytes()
    val atlas=ExpeditionAtlasAsset.decode(packed.inputStream())
    check(atlas.isDirect && atlas.isReadOnly && atlas.order()==ByteOrder.LITTLE_ENDIAN)
    check(atlas.position()==0 && atlas.limit()==956416 && atlas.capacity()==956416)
    val second=atlas.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN)
    atlas.position(948)
    check(second.position()==0)
    check(runCatching { atlas.put(0, 1.toByte()) }.exceptionOrNull() is ReadOnlyBufferException)
    check((954816 until 956416).all { second.get(it)==0.toByte() })
    val corrupt=packed.copyOf().apply { this[20]=(this[20].toInt() xor 1).toByte() }
    for (bad in listOf(packed.copyOf(packed.size-1), packed+0.toByte(), corrupt)) {
        check(runCatching { ExpeditionAtlasAsset.decode(bad.inputStream()) }.isFailure)
    }
    println("EXPEDITION_ATLAS_OWNERSHIP_PASS")
}
