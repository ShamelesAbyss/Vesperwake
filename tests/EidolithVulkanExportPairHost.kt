// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import com.shamelessabyss.vesperwake.eidolith.EidolithVulkanExportPolicy.Description
import com.shamelessabyss.vesperwake.eidolith.EidolithVulkanExportPolicy.Receipt
import java.util.concurrent.atomic.AtomicBoolean

fun main() {
    val sampled = 1L shl 8
    val render = 1L shl 9
    val overlay = 1L shl 11
    val bits = sampled or render or overlay
    val a = Description(10, 137, 73, 1, 1, bits, false)
    val b = a.copy(id = Long.MIN_VALUE, usage = bits or 14)
    val receipt = Receipt(43, a.id, b.id)
    fun valid(x: Description = a, y: Description = b, r: Receipt = receipt,
              generation: Long = 43) = EidolithVulkanExportPolicy.matches(r, generation, x, y, 137, 73, 1, bits)
    check(valid()) // Unsigned hardware ID bits may appear as a negative Java long.
    check(!valid(r = receipt.copy(generation = 44)))
    check(!valid(generation = 0))
    check(!valid(r = receipt.copy(firstId = 0), x = a.copy(id = 0)))
    check(!valid(r = receipt.copy(secondId = a.id), y = b.copy(id = a.id))) // aliases with two wrappers
    check(!valid(r = Receipt(43, b.id, a.id))) // exact recorder slot order
    check(!valid(x = a.copy(width = 136)))
    check(!valid(y = b.copy(height = 74)))
    check(!valid(y = b.copy(format = 2)))
    check(!valid(y = b.copy(layers = 2)))
    check(!valid(x = a.copy(closed = true)) && !valid(y = b.copy(closed = true)))
    for (usage in longArrayOf(sampled, render, overlay)) check(!valid(y = b.copy(usage = bits xor usage)))

    check(EidolithVulkanExportPolicy.authorize(receipt, 43, a, b, 137, 73, 1, bits) { it === receipt })
    check(!EidolithVulkanExportPolicy.authorize(receipt, 43, a, b, 137, 73, 1, bits) { false })
    check(!EidolithVulkanExportPolicy.authorize(receipt, 43, a, b, 137, 73, 1, bits) {
        throw IllegalStateException("synthetic recorder failure")
    })
    var checkedRecorder = false
    check(!EidolithVulkanExportPolicy.authorize(receipt, 43, a, b.copy(id = a.id), 137, 73, 1, bits) {
        checkedRecorder = true
        true
    } && !checkedRecorder)

    val first = Any()
    val second = Any()
    val declined = EidolithOwnedExportPair(receipt, first, second)
    check(declined.transferWhenAccepted<String> { x, y -> check(x === first && y === second); null } == null)
    check(declined.takeBack()?.let { it.first === first && it.second === second } == true)
    check(declined.takeBack() == null)
    val thrown = EidolithOwnedExportPair(receipt, first, second)
    check(runCatching { thrown.transferWhenAccepted<String> { _, _ -> error("synthetic failure") } }.isFailure)
    check(thrown.takeBack()?.let { it.first === first && it.second === second } == true)
    val duplicate = EidolithOwnedExportPair(receipt, first, first)
    check(duplicate.transferWhenAccepted<String> { _, _ -> error("duplicate wrapper") } == null)
    check(duplicate.takeBack()?.first === first)
    val accepted = EidolithOwnedExportPair(receipt, first, second)
    val offWorkerRejected = AtomicBoolean(false)
    Thread {
        offWorkerRejected.set(accepted.takeBack() == null &&
            accepted.transferWhenAccepted<String> { _, _ -> error("wrong owner thread") } == null)
    }.apply { start(); join() }
    check(offWorkerRejected.get())
    check(accepted.transferWhenAccepted { x, y ->
        check(x === first && y === second)
        check(accepted.takeBack() == null)
        check(accepted.transferWhenAccepted<String> { _, _ -> error("reentrant move") } == null)
        "adopted"
    } == "adopted")
    check(accepted.takeBack() == null &&
        accepted.transferWhenAccepted<String> { _, _ -> error("one-shot move") } == null)
    println("EIDOLITH_VULKAN_EXPORT_PAIR_HOST_PASS: descriptors, exact IDs, duplicate aliases, failed and one-shot transfer")
}
