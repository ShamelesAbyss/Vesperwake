// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.util.AtomicFile
import java.nio.file.Path

/** The store hands out exactly its private SlotDirectory basename on its world lane. */
internal fun writeEidolithFoldAtomic(path:Path,bytes:ByteArray) {
    val atomic=AtomicFile(path.toFile())
    val stream=atomic.startWrite()
    try { stream.write(bytes); atomic.finishWrite(stream) }
    catch (e:Exception) { atomic.failWrite(stream); throw e }
}
