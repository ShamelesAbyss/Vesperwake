// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import com.shamelessabyss.vesperwake.core.SlotDirectory
import com.shamelessabyss.vesperwake.core.WorldCreationStatus
import com.shamelessabyss.vesperwake.core.WorldSlot
import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.UUID
import java.util.zip.CRC32

/** An isolated Tiny expedition. All observations, visits and harvesting go
 * through normal JNI. Neither runtime has access to any existing player slot. */
internal object PathlightJourney {
    private const val VISIT = 274
    private const val BRD1 = 0x42524431
    private const val BND1 = 0x424e4431
    private const val WLD1 = 0x574c4431
    private const val WLF1 = 0x574c4631

    fun verify(runner: Instrumentation) {
        if (!BuildConfig.EIDOLITH_NATIVE) return
        val root = Files.createTempDirectory(runner.targetContext.cacheDir.toPath(), "pathlight-")
        val slot = WorldSlot.ONE
        try {
            val bonded = detached(runner) { rt ->
                val id = 0x0606060606060606L
                val start = checkNotNull(rt.forgeCreate(11, UUID(id, id), 0, 1, null, IntArray(24)))
                val store = SlotDirectory(root)
                check(store.createContinentalWithReceipt(slot, start).status == WorldCreationStatus.CREATED)
                val field = Field(rt, start)
                check(field.page(108).all { it == 0 })
                for (n in 1..225) {
                    if (n == 12 || n == 24) {
                        val x = if (n == 12) 151 else 152
                        check(rt.worldWorkMine(field.sid, n.toLong(), x, -14) == 3)
                    }
                    field.step(if (n < 180) 0.0 else 1.0, n >= 180 && n % 48 == 0)
                }
                val birth = field.page(106)
                check(birth[0] == BRD1 && birth[3] == 273 && field.act(birth[1], 273) == 1)
                repeat(30) { field.step() }
                val family = field.save()
                field.visit(0)
                repeat(119) { field.step() }
                val early = field.bond()
                check(early[2] == 4 && early[7] == 1 && field.act(early[1], VISIT) == 0)
                field.step()
                field.visit(1)
                val save = field.save()
                check(save.size == family.size + 24)
                check(field.bond().slice(2..7) == listOf(6, 0, 2, 2, 26, 0))
                val data = ByteBuffer.wrap(save)
                val at = (0..save.size - 116).single { data.getInt(it) == BRD1 }
                val old = ByteBuffer.wrap(family)
                val original = (0..family.size - 92).single { old.getInt(it) == BRD1 }
                check(family.copyOfRange(original, original + 92).contentEquals(save.copyOfRange(at, at + 92)))
                check(data.getInt(at + 92) == BND1)
                check(data.getLong(at + 96) == 255L && data.getLong(at + 104) == 375L)
                val crc = CRC32().apply { update(save, at, 112) }
                check(data.getInt(at + 112) == crc.value.toInt())
                check(store.commitCurrent(slot, start, save))
                // The original session proves the fawn reaches this exact sprig.
                repeat(90) { field.step() }
                val live = field.bond()
                check(live.slice(10..15) == listOf(163, -14, 111, 4, 1, 20))
                field.verifyYoung(live)
                save
            }

            detached(runner) { rt ->
                val store = SlotDirectory(root)
                check(store.open(slot).mayAutosave)
                val disk = checkNotNull(store.files(slot).primary.bytes)
                check(bonded.contentEquals(disk))
                val field = Field(rt, disk)
                val away = field.bond()
                check(away[2] == 1 && away[4] == 2 && away[15] == 20)
                repeat(90) { field.step() }
                val lead = field.bond()
                check(lead[2] == 7 && lead.slice(10..13) == listOf(163, -14, 111, 4))
                field.verifyYoung(lead)
                val distant = field.page(0, WLD1)
                check(field.act(distant[10], lead[12]) == 0)
                check(rt.worldTile(163, -14) == 1 && field.stock() == 0)
                repeat(14) { field.step(1.0) }
                val nearby = field.page(0, WLD1)
                check(nearby.slice(17..18) == lead.slice(10..11) && nearby[26] == lead[12])
                check(field.act(nearby[10], nearby[26]) == 1)
                check(field.act(nearby[10], nearby[26]) == 0)
                check(rt.worldTile(163, -14) == 0 && field.stock() == 1)
                check(field.bond().slice(10..11) != lead.slice(10..11))
                val harvested = field.save()
                check(store.commitCurrent(slot, disk, harvested))
                val resumed = Field(rt, checkNotNull(store.files(slot).primary.bytes))
                check(resumed.bond()[15] == 20 && resumed.stock() == 1 && rt.worldTile(163, -14) == 0)
            }
            android.util.Log.i("Pathlight", "PATHLIGHT_JNI_PASS seed=11 visits=255,375 trust=20 gather=111 at=163,-14 moss=+1 cold=1")
        } finally {
            Files.deleteIfExists(root.resolve(slot.basename))
            Files.deleteIfExists(root.resolve(slot.basename + ".verified"))
            Files.deleteIfExists(root.resolve(slot.basename + ".new"))
            Files.deleteIfExists(root)
        }
    }

    private fun <T> detached(runner: Instrumentation, run: (EidolithNativeRuntime) -> T): T {
        val rt = EidolithNativeRuntime()
        try {
            check(rt.start())
            return run(rt)
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }

    private class Field(private val rt: EidolithNativeRuntime, bytes: ByteArray) {
        val sid = rt.worldDecode(bytes)
        private val pose = DoubleArray(3)
        private val meta = LongArray(3)

        init { check(sid > 0 && bytes.contentEquals(save())) }

        fun save() = checkNotNull(rt.worldEncode())

        fun step(dx: Double = 0.0, jump: Boolean = false) {
            check(rt.worldStepTick(dx, jump, pose, meta) >= 0)
        }

        fun act(revision: Int, verb: Int, rune: Int = 0) = rt.waterRoad(sid, revision, verb, rune, IntArray(28))

        fun page(index: Int, query: Int = RootsPanel.QUERY) = IntArray(28).also {
            check(rt.waterRoad(sid, index, 0, query, it) == 0)
            if (query != RootsPanel.QUERY) check(it[0] == query)
        }

        fun bond() = page(108).also {
            check(it[0] == BND1)
            val card = checkNotNull(QuietVisit.read(it))
            check(card.ready == (it[3] == 274) && card.visits == it[4])
        }

        fun stock(): Int {
            val stock = IntArray(6)
            check(rt.worldReadSnapshot(pose, stock, LongArray(4)) == 0)
            return stock[1]
        }

        fun visit(count: Int) {
            val offer = bond()
            check(offer.slice(2..7) == listOf(5, VISIT, count, 2, 26, 0))
            verifyYoung(offer)
            val before = save()
            check(act(offer[1] xor 1, VISIT) == 0 && act(offer[1], VISIT, 1) == 0)
            check(before.contentEquals(save()))
            check(act(offer[1], VISIT) == 1)
            val after = save()
            check(after.size == before.size + if (count == 0) 24 else 0)
            check(act(offer[1], VISIT) == 0 && after.contentEquals(save()))
            check(bond()[15] == 10 * (count + 1) && stock() == 0)
        }

        fun verifyYoung(state: IntArray) {
            var seen = 0
            repeat(5) { n ->
                val rows = page(n, WLF1)
                for (j in 1 until rows.size step 9) {
                    if (rows[j + 5] and 0x10000 == 0) continue
                    check(rows[j] == state[6])
                    check(Math.floorDiv(rows[j + 1], 16) == state[8])
                    check(Math.floorDiv(rows[j + 2], 16) == state[9])
                    check(rows[j + 7] == 164 && rows[j + 8] == -14)
                    seen++
                }
            }
            check(seen == 1)
        }
    }
}
