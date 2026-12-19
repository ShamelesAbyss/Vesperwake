// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ReadOnlyBufferException

private val layout = EidolithTerrainBankLayout
private fun pixelOf(id: Int): Int = layout.bounds(id).let { it.top * layout.ROW_BYTES + it.left * 4 }
private fun stockBytes(): ByteBuffer = ByteBuffer.allocateDirect(layout.BYTE_COUNT).apply {
    for (i in 0 until capacity() step 4) {
        put(i, 80)
        put(i + 1, 32)
        put(i + 2, 8)
        put(i + 3, 255.toByte())
    }
}
private fun view(b: ByteBuffer) = b.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN)

fun main() {
    check(layout.WIDTH == 384 && layout.HEIGHT == 360 && layout.BYTE_COUNT == 552_960)
    check(layout.bounds(0) == EidolithTerrainBankLayout.Bounds(0, 0, 24, 24))
    check(layout.bounds(239) == EidolithTerrainBankLayout.Bounds(360, 336, 384, 360))
    check(runCatching { layout.bounds(-1) }.isFailure && runCatching { layout.bounds(240) }.isFailure)
    for (mask in 0..15) for (variant in 0..2) {
        val id = PrismaAtlas.terrainId(Tile.STONE.ordinal, mask, variant)
        check(id == layout.FIRST_SHALE_ID + mask * 3 + variant)
        check(layout.bounds(id).top in 144..192 && layout.bounds(id).bottom <= 216)
    }
    check(layout.FIRST_SHALE_ID == 96 && layout.LAST_SHALE_ID == 143)

    val stock = view(stockBytes())
    val shale = stockBytes().apply {
        for (id in layout.FIRST_SHALE_ID..layout.LAST_SHALE_ID) put(pixelOf(id), 17)
    }.let(::view)
    fun select(b: ByteBuffer?) = layout.select(stock, b) { it }
    fun fallback(b: ByteBuffer?) {
        val result = select(b)
        check(result.art.epoch == 1L && result.bank === stock)
    }
    fallback(null)
    fallback(stock)
    fallback(view(stockBytes()))
    val opaqueNotRequiredForStock = view(stockBytes().apply { put(pixelOf(96) + 3, 0) })
    val stockOnly = layout.select(opaqueNotRequiredForStock, null) { error("stock-only selection read pixels") }
    check(stockOnly.art.epoch == 1L && stockOnly.bank === opaqueNotRequiredForStock)
    val choice = select(shale)
    check(choice.art.epoch == 2L && choice.bank === shale)
    val canvas = view(choice.bank)
    val native = view(choice.bank)
    canvas.get()
    check(native.position() == 0 && choice.bank.position() == 0)
    check(native[pixelOf(96)] == 17.toByte() && native[pixelOf(95)] == 80.toByte())
    check(runCatching { native.put(0, 0) }.exceptionOrNull() is ReadOnlyBufferException)

    fallback(view(ByteBuffer.allocateDirect(layout.BYTE_COUNT - 1)))
    fallback(view(ByteBuffer.allocateDirect(layout.BYTE_COUNT + 1)))
    fallback(view(shale).apply { limit(limit() - 1) })
    fallback(view(shale).apply { position(1) })
    fallback(shale.asReadOnlyBuffer().order(ByteOrder.BIG_ENDIAN))
    fallback(ByteBuffer.allocate(layout.BYTE_COUNT).let(::view))
    fallback(stockBytes().apply { put(pixelOf(96), 17) })
    for (id in listOf(0, 95, 144, 239)) {
        fallback(stockBytes().apply { put(pixelOf(96), 17); put(pixelOf(id), 11) }.let(::view))
    }
    fallback(stockBytes().apply {
        put(pixelOf(96), 17)
        put(pixelOf(143) + 3, 128.toByte())
    }.let(::view))
    var escapedScratch: ByteBuffer? = null
    val baked = checkNotNull(layout.bakedCopy(stock) { scratch ->
        escapedScratch = scratch
        scratch.put(pixelOf(96), 17)
        scratch.position(8)
        true
    })
    check(select(baked).art == EidolithTerrainBankLayout.Art.SHALE_V1)
    checkNotNull(escapedScratch).put(pixelOf(96), 41)
    check(baked[pixelOf(96)] == 17.toByte() && stock[pixelOf(96)] == 80.toByte())
    check(runCatching { baked.put(0, 0) }.exceptionOrNull() is ReadOnlyBufferException)
    check(layout.bakedCopy(stock) { false } == null)
    check(layout.bakedCopy(stock) { error("test baker failure") } == null)
    check(layout.bakedCopy(stock) { throw UnsatisfiedLinkError("test missing baker") } == null)
    check(layout.bakedCopy(view(ByteBuffer.allocateDirect(layout.BYTE_COUNT - 1))) {
        error("reject before bake")
    } == null)
    check(stock.position() == 0 && shale.position() == 0)
    println("EIDOLITH_TERRAIN_BANK_LAYOUT_PASS: descriptor bounds, shared read-only views, exact stone-only bytes, alpha and fallback")
}
