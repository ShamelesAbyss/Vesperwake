// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import com.shamelessabyss.vesperwake.core.EidolithViewportWire
import java.nio.ByteBuffer

/** Opt-in separate test runner; success requires an actual Android Rust round trip. */
class EidolithJniLabSmoke : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val reply = Bundle()
        try {
            val packet = EidolithViewportWire().prepare(
                left = -17, top = 65, width = 3, height = 2,
                tiles = intArrayOf(0, 4, 4, 5, 3, 4), ore = byteArrayOf(0, 0, 1, 0, 0, 2),
            )
            val input = ByteBuffer.allocateDirect(packet.size).put(packet.snapshot()).apply { flip() }
            val output = ByteBuffer.allocateDirect(EidolithJniLab.MAX_OUTPUT_BYTES)
            val written = EidolithJniLab.prepare(input.asReadOnlyBuffer(), output)
            check(written == 50) { "EIDOLITH JNI wrote $written bytes, expected EDF1 golden length" }
            check((0..3).map { output.get(it).toInt().toChar() }.joinToString("") == "EDF1")
            check((34..39).map { output.get(it).toInt() } == listOf(0, 3, 5, 4, 3, 6))
            check(EidolithJniLab.prepare(input, output.asReadOnlyBuffer()) == EidolithJniLab.BAD_BUFFER)
            val seeded = EidolithSeededFrame.verify()
            reply.putString("stream", "\nEIDOLITH_ANDROID_JNI_ROUNDTRIP_PASS\nEIDOLITH_ANDROID_JNI_SEEDED_FRAME_PASS: $seeded\n")
            finish(Activity.RESULT_OK, reply)
        } catch (failure: Throwable) {
            reply.putString("stream", "\nEIDOLITH_ANDROID_JNI_ROUNDTRIP_FAIL: $failure\n")
            finish(Activity.RESULT_CANCELED, reply)
        }
    }
}
