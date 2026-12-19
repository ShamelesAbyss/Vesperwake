// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

/** Policy only. Vulkan provenance depends on the trusted in-process recorder receipt. */
internal object EidolithVulkanExportPolicy {
    data class Receipt(val generation: Long, val firstId: Long, val secondId: Long)
    data class Description(
        val id: Long, val width: Int, val height: Int, val format: Int,
        val layers: Int, val usage: Long, val closed: Boolean,
    )

    fun matches(
        receipt: Receipt, requestedGeneration: Long, first: Description, second: Description,
        width: Int, height: Int, requiredFormat: Int, requiredUsage: Long,
    ): Boolean {
        if (requestedGeneration <= 0 || receipt.generation != requestedGeneration ||
            width !in 1..192 || height !in 1..128 || requiredUsage == 0L ||
            first.id == 0L || second.id == 0L || first.id == second.id ||
            first.id != receipt.firstId || second.id != receipt.secondId) return false
        fun accepted(desc: Description) = !desc.closed && desc.width == width && desc.height == height &&
            desc.format == requiredFormat && desc.layers == 1 && (desc.usage and requiredUsage) == requiredUsage
        return accepted(first) && accepted(second)
    }

    /** Metadata is only identity; the trusted bridge must also confirm the active recorder offer. */
    fun authorize(
        receipt: Receipt, generation: Long, first: Description, second: Description,
        width: Int, height: Int, format: Int, usage: Long,
        verifyActiveRecorderReceipt: (Receipt) -> Boolean,
    ): Boolean = matches(receipt, generation, first, second, width, height, format, usage) &&
        try { verifyActiveRecorderReceipt(receipt) } catch (_: Exception) { false }
}

/** Two caller-owned refs: a failed, wrong-worker, or rejected transfer does not close either one. */
internal class EidolithOwnedExportPair<T: Any>(
    val receipt: EidolithVulkanExportPolicy.Receipt,
    first: T,
    second: T,
) {
    private val worker = Thread.currentThread()
    private var owned: Pair<T,T>? = first to second
    private var transferring = false

    fun <R: Any> transferWhenAccepted(accept: (T,T) -> R?): R? {
        if (Thread.currentThread() !== worker || transferring) return null
        val refs = owned ?: return null
        if (refs.first === refs.second) return null
        transferring = true
        try {
            val result = accept(refs.first, refs.second) ?: return null
            owned = null
            return result
        } finally { transferring = false }
    }

    /** Take back the original handles for caller disposal after rejection; unavailable after transfer. */
    fun takeBack(): Pair<T,T>? {
        if (Thread.currentThread() !== worker || transferring) return null
        return owned.also { owned = null }
    }
}
