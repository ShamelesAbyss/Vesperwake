// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import com.shamelessabyss.vesperwake.core.SlotDirectory
import com.shamelessabyss.vesperwake.core.WorldCreationStatus
import com.shamelessabyss.vesperwake.core.WorldSlot
import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.UUID
import kotlin.math.sign

/** A detached expedition through the production JNI and slot writer. Neither
 * native handle has a reference to the player's worlds or live session. */
internal object SeedkinJourney {
    private const val BRD1 = 0x42524431
    private const val WLF1 = 0x574c4631
    private const val YOUNG = 1 shl 16
    private const val LEAVE_MOSS = 273

    fun verify(runner: Instrumentation) {
        if (!BuildConfig.EIDOLITH_NATIVE) return
        val root = Files.createTempDirectory(runner.targetContext.cacheDir.toPath(), "seedkin-")
        val slot = WorldSlot.ONE
        try {
            val (born, saved) = detached(runner) { rt ->
                val id = 0x0606060606060606L
                val initial = checkNotNull(rt.forgeCreate(11, UUID(id, id), 0, 1, null, IntArray(24)))
                val store = SlotDirectory(root)
                check(store.createContinentalWithReceipt(slot, initial).status == WorldCreationStatus.CREATED)
                val sid = rt.worldDecode(initial)
                check(sid > 0 && initial.contentEquals(rt.worldEncode()))
                val pose = DoubleArray(3)
                val meta = LongArray(3)
                for (n in 1..225) {
                    if (n == 12 || n == 24) {
                        val x = if (n == 12) 151 else 152
                        check(rt.worldTile(x, -14) == 1)
                        check(rt.worldWorkMine(sid, n.toLong(), x, -14) == 3)
                        check(rt.worldTile(x, -14) == 0)
                    }
                    check(rt.worldStepTick(if (n < 180) 0.0 else 1.0, n >= 180 && n % 48 == 0, pose, meta) >= 0)
                }
                val before = checkNotNull(rt.worldEncode())
                val offer = family(rt, sid)
                check(offer.slice(2..15) == listOf(4, LEAVE_MOSS, 2, 2, 26, 1, 5, 0, 164, -14, 155, -14, 167, -14)) {
                    "Seed 11 offer at tick 225 ${offer.toList()}"
                }
                check(moss(rt) == 2)
                val pair = checkNotNull(NightStores.read(rt,sid,true,true).grazers)
                check(pair.species == "Banner deer" && pair.nest == null)
                verifyActors(rt, sid, offer)
                val scratch = IntArray(28)
                check(rt.waterRoad(sid, offer[1] xor 1, LEAVE_MOSS, 0, scratch) == 0)
                check(rt.waterRoad(sid, offer[1], LEAVE_MOSS, 1, scratch) == 0)
                check(offer.contentEquals(family(rt, sid)) && before.contentEquals(rt.worldEncode()))
                check(rt.waterRoad(sid, offer[1], LEAVE_MOSS, 0, scratch) == 1)
                val paid = checkNotNull(rt.worldEncode())
                val child = family(rt, sid)
                check(child.slice(2..9) == listOf(5, 0, 0, 2, 26, 1, 5, 3))
                check(child.slice(10..15) == offer.slice(10..15) && child[18] == 0)
                check(moss(rt) == 0)
                // A first interaction may activate the entire Roots ledger.
                // Check the nursery itself, independently of outer file size.
                check(records(before).isEmpty())
                val at = records(paid).single()
                val record = ByteBuffer.wrap(paid, at, 92).slice()
                check(record.get(5).toInt() == child[6] && record.get(7).toInt() == child[9])
                check(record.getLong(8) == id && record.getLong(16) == id)
                check(record.getLong(24) == 11L && record.getLong(56) == 225L)
                for ((i, word) in listOf(12, 13, 14, 15, 10, 11).withIndex()) {
                    check(record.getInt(64 + 4 * i) == child[word])
                }
                val crc = java.util.zip.CRC32().apply { update(paid, at, 88) }
                check(record.getInt(88) == crc.value.toInt())
                verifyActors(rt, sid, child)
                check(rt.waterRoad(sid, offer[1], LEAVE_MOSS, 0, scratch) == 0)
                check(paid.contentEquals(rt.worldEncode()))
                check(store.commitCurrent(slot, initial, paid))
                child to paid
            }

            // The first runtime has been destroyed. Only the committed primary
            // passes to the new runtime, never a retained herd or a live handle.
            detached(runner) { rt ->
                val disk = SlotDirectory(root)
                check(disk.open(slot).mayAutosave)
                val bytes = checkNotNull(disk.files(slot).primary.bytes)
                check(saved.contentEquals(bytes))
                val sid = rt.worldDecode(bytes)
                check(sid > 0 && bytes.contentEquals(rt.worldEncode()))
                val away = family(rt, sid)
                check(away[2] == 6 && away.slice(3..15) == born.slice(3..15) && moss(rt) == 0)
                val settled = checkNotNull(NightStores.read(rt,sid,true,true).grazers)
                check(settled.species == "Banner deer" && settled.nest == NightStores.Location("Nest",164,-15))
                check(bytes.contentEquals(rt.worldEncode()))
                verifyActors(rt, sid, away)
                val pose = DoubleArray(3)
                val meta = LongArray(3)
                check(rt.worldReadSnapshot(pose, IntArray(6), LongArray(4)) == 0)
                val approach = sign(born[10] + .5 - pose[0])
                var moved = false
                repeat(210) { n ->
                    val axis = if (n in 30..65) approach else 0.0
                    check(rt.worldStepTick(axis, false, pose, meta) >= 0)
                    val live = family(rt, sid)
                    check(live[2] in 5..6 && live[18] == n + 1)
                    check(live.slice(3..15) == born.slice(3..15))
                    if (live[2] == 5 && live[16] != born[16]) moved = true
                    if (n == 29 || n == 209) {
                        check(live[2] == 5)
                        verifyActors(rt, sid, live)
                    }
                }
                check(moved && moss(rt) == 0)
                check(disk.commitCurrent(slot, bytes, checkNotNull(rt.worldEncode())))
            }
            android.util.Log.i("Seedkin", "SEEDKIN_JNI_PASS seed=11 parents=155,167 moss=2->0 drives=1,5->3 young=1 coldReopen=1 age=210")
        } finally {
            Files.deleteIfExists(root.resolve(slot.basename))
            Files.deleteIfExists(root.resolve(slot.basename + ".verified"))
            Files.deleteIfExists(root.resolve(slot.basename + ".new"))
            Files.deleteIfExists(root)
        }
    }

    private fun <T> detached(runner: Instrumentation, block: (EidolithNativeRuntime) -> T): T {
        val rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            return block(rt)
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }

    private fun moss(rt: EidolithNativeRuntime): Int {
        val stock = IntArray(6)
        check(rt.worldReadSnapshot(DoubleArray(3), stock, LongArray(4)) == 0)
        return stock[1]
    }

    private fun family(rt: EidolithNativeRuntime, sid: Long) = IntArray(28).also {
        check(rt.waterRoad(sid, 106, 0, RootsPanel.QUERY, it) == 0 && it[0] == BRD1)
    }

    private fun records(bytes: ByteArray): List<Int> {
        val data = ByteBuffer.wrap(bytes)
        return (0..bytes.size - 92).filter { data.getInt(it) == BRD1 }
    }

    private fun verifyActors(rt: EidolithNativeRuntime, sid: Long, family: IntArray) {
        val reading = checkNotNull(FieldFamily.read(family))
        check(reading.ready == (family[2] == 4))
        var children = 0
        val homes = mutableSetOf<Pair<Int, Int>>()
        val page = IntArray(28)
        repeat(5) {
            check(rt.waterRoad(sid, it, 0, WLF1, page) == 0 && page[0] == WLF1)
            for (j in 1 until page.size step 9) {
                val home = page[j + 7] to page[j + 8]
                if (page[j] >= 4 && page[j+4] in 0..12 && page[j + 5] and YOUNG != 0) {
                    check(page[j + 5] in YOUNG..(YOUNG + 1))
                    check(page[j] == family[6] && home == (family[10] to family[11]))
                    check(page[j + 1] == family[16] && page[j + 2] == family[17])
                    // Project the same live row once as a secondary animal and
                    // once as focus. Both must keep its feet at the same height.
                    val cx = page[j+1] / 16.0
                    val cy = page[j+2] / 16.0
                    val focus = IntArray(28).apply { this[0] = 0x574c4431 }
                    val extra = checkNotNull(WildScene.read(rt, sid, focus))
                    val batch = LumenQuadBatch(18)
                    extra.draw(batch, 400f, 400f, cx, cy, 40f, true)
                    val off = (0 until batch.count).single { batch.floats[it*16+2] == 28f } * 16
                    check(batch.floats[off+1] == 406f && batch.floats[off+7] in 0f..1f)
                    check(batch.floats[off+12] == 1f)
                    check((0 until batch.count).count { batch.floats[it*16+12] == 1f } == 1)
                    val expected = batch.floats.copyOfRange(off, off+16)
                    page.copyInto(focus, 1, j, j+7)
                    focus[6] = focus[6] and 1
                    val scene = checkNotNull(WildScene.read(rt, sid, focus))
                    check(scene.focusYoung)
                    batch.clear()
                    WaterRoad(IntArray(28), sid, focus).animal(batch, 400f, 400f, cx, cy, 40f,
                        true, true, scene.focusMark, scene.focusYoung)
                    check(batch.count == 1 && expected.contentEquals(batch.floats.copyOf(16)))
                    children++
                } else if (page[j] == family[6]) homes.add(home)
            }
        }
        check(children == if (family[2] == 5) 1 else 0)
        if (family[2] == 4) {
            check((family[12] to family[13]) in homes && (family[14] to family[15]) in homes)
        }
    }
}
