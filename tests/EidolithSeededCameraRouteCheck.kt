// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import com.shamelessabyss.vesperwake.eidolith.EidolithSeededCameraRoute.Point
import java.io.File
import java.nio.ByteBuffer

private fun bytes(buffer: ByteBuffer): ByteArray =
    ByteArray(buffer.remaining()).also { buffer.get(it) }

private inline fun rejected(block: () -> Unit) {
    check(runCatching(block).exceptionOrNull() is IllegalArgumentException)
}

fun main(args: Array<String>) {
    check(args.size == 1)
    val plan = EidolithSeededCameraRoute.referenceLoop()
    check(plan.size == 5 && plan.concealedLumenCells > 0)
    check(plan[0] == plan[4])
    check((0..3).map { plan[it].expectedGridHex }.distinct().size == 4)

    val direct = plan.newRustInput()
    check(direct.isDirect && direct.isReadOnly)
    val wire = bytes(direct)
    check(wire.contentEquals(bytes(plan.newRustInput())))
    check(wire.contentEquals(bytes(EidolithSeededCameraRoute.referenceLoop().newRustInput())))
    check(wire.size == 16 + 10 * 10 * 2)
    // The union of the crops contains at least one genuinely concealed Lumen cell.
    check((2..6).any { row -> (2..6).any { col ->
        val at = 16 + 2 * (row * 10 + col)
        wire[at] == 4.toByte() && wire[at + 1] == 0.toByte()
    } })

    with(EidolithSeededCameraRoute) {
        val origin = Point(-18, 5)
        val mutable = mutableListOf(Point(-18, 5), Point(-17, 5))
        val copied = prepare(1, origin, 5, 4, mutable)
        mutable.clear()
        check(copied.size == 2 && copied[1].origin == Point(-17, 5))
        rejected { prepare(1, origin, 5, 4, mutable) }
        rejected { prepare(1, origin, 5, 4, listOf(Point(-16, 5))) }
        rejected { prepare(1, origin, 5, 4, listOf(origin, origin)) }
        rejected { prepare(1, Point(Int.MIN_VALUE, Int.MAX_VALUE), 5, 4, listOf(origin)) }
        rejected { prepare(1, origin, 97, 4, listOf(origin)) }
        rejected { prepare(1, origin, 5, 4, List(MAX_CROPS + 1) { origin }) }
    }

    val target = File(args.single())
    File(target, "route.edl1").writeBytes(wire)
    File(target, "route.txt").printWriter().use { out ->
        for (i in 0 until plan.size) {
            val crop = plan[i]
            out.println("${crop.origin.left} ${crop.origin.top} ${crop.expectedGridHex}")
        }
    }
}
