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
        kinroot(runner, fatebound = false)
        val plantedGrove = kinroot(runner, fatebound = true)
        val planted = detached(runner) { rt ->
            ShuttleCrossingChecks.plant(rt, stump(rt, fatebound = false))
        }
        detached(runner) { rt -> ShuttleCrossingChecks.reopen(Field(rt, planted)) }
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
        rainCoppice(runner, plantedGrove)
    }

    /** Both walks start after the same two visits and normal poplar harvest.
     * Do not decode here. The young grazer must approach from the west. */
    private fun stump(rt: EidolithNativeRuntime, fatebound: Boolean): Field {
        val id = 0x0606060606060606L
        val birth = if (fatebound) rt.forgeBirth(50, UUID(id, id), 0, 1, null, IntArray(24), 0)
            else rt.forgeCreate(50, UUID(id, id), 0, 1, null, IntArray(24))
        val field = Field(rt, checkNotNull(birth))
        with(field) {
            for (n in 1..348) {
                if (n == 12 || n == 24) {
                    check(rt.worldWorkMine(sid, n.toLong(), if (n == 12) 144 else 145, 2) == 3)
                }
                step(if (n < 180) 0.0 else 1.0, n >= 180 && n % 48 == 0)
            }
            val pair = page(106)
            check(pair[0] == BRD1 && pair[3] == 273 && act(pair[1], 273) == 1)
            repeat(30) { step() }
            for (count in 0..1) {
                if (count == 1) repeat(120) { step() }
                val quote = bond()
                check(quote[3] == VISIT && quote[4] == count && act(quote[1], VISIT) == 1)
            }
            repeat(90) { step() }
            for (verb in 120..123) grove(verb)
            repeat(18) { step(1.0) }
            repeat(3) { strike ->
                if (strike > 0) repeat(12) { step() }
                grove(124)
            }
            repeat(20) { step() }
            grove(125)
        }
        return field
    }

    /** No injected supplies or companion state. Follow the same young animal
     * from two quiet visits to a harvested banner poplar, then carry only the
     * saved grove into new runtimes for the growth and coppice surveys. */
    private fun kinroot(runner: Instrumentation, fatebound: Boolean): ByteArray {
        // The current Forge rolls Gilded Rot here. Preserve the uncommitted
        // history of the legacy world through both cold restarts.
        val expectedBlight = if (fatebound) 2 else 0
        val disk = detached(runner) { rt ->
            with(stump(rt, fatebound)) {
                repeat(73) { step() }
                check(page(0, WLD1)[24] == expectedBlight)
                val path = bond()
                check(path[2] == 9 && path.slice(8..14) == listOf(164, 6, 170, 7, 126, 2, 0))
                verifyGuide(path, arrived = false)
                check(page(107).slice(1..6) == listOf(0, 170, 7, 12, 2280, 2280))
                repeat(263) { step() }
                val earlier = page(1)
                check(earlier[3] == 126 && earlier[25] == 1 && page(107)[1] == 0)
                step()
                val waiting = bond()
                check(waiting.slice(8..14) == listOf(170, 6, 170, 7, 126, 2, 1))
                verifyGuide(waiting, arrived = true)
                val planting = page(107)
                check(planting.slice(0..6) == listOf(0x49524731, 3, 170, 7, 12, 2280, 1520))
                check("Companion" in checkNotNull(PlantingWindow.read(planting)).message)
                // The same button in the same slot now promises a faster tree.
                // Replaying the pre-arrival quote cannot consume the only seed.
                val before = save()
                check(act(earlier[1], 126, 6) == 0 && before.contentEquals(save()))
                val fresh = page(1)
                check(fresh[3] == 126 && fresh[1] != earlier[1] && fresh[25] == 1)
                grove(126)
                check(poplar() == 1 && page(107).all { it == 0 })
                repeat(600) { step() }
                save()
            }
        }
        val cut = detached(runner) { rt ->
            with(Field(rt, disk)) {
                check(poplar() == 1)
                repeat(919) { step() }
                check(poplar() == 1 && 131 !in page(1).slice(3..6))
                repeat(30) { step() }
                check(poplar() == 2 && stock() == 0 && page(1)[24] == 21)
                grove(131)
                check(poplar() == 1 && stock() == 2 && page(1)[24] == 20)
                save()
            }
        }
        detached(runner) { rt ->
            with(Field(rt, cut)) {
                val regrowth = page(1)
                check(poplar() == 1 && 131 !in regrowth.slice(3..6))
                check(regrowth[8] == 10 && regrowth[24] == 20 && stock() == 2)
                check(bond()[15] == 20 && page(0, WLD1)[24] == expectedBlight)
            }
        }
        android.util.Log.i("Pathlight", "KINROOT_COPPICE_PASS fatebound=$fatebound stale=0 moss=2 cold=2")
        return disk
    }

    /** Cut the very same poplar just before or during its first shower.
     * Both saves reopen under clear skies. Only the original cut can set
     * the deadline, even though both shoots lived through the rain. */
    private fun rainCoppice(runner: Instrumentation, planted: ByteArray) {
        val before = detached(runner) { rt ->
            with(Field(rt, planted)) {
                check(tick() == 1587L && poplar() == 1)
                repeat(5370 - 1587) { step() }
                check(rt.worldElevation(170) == 7 && rt.worldTile(170, 7) == 1)
                check((1..32).all { rt.worldTile(170, 7 - it) == 0 })
                check(tick() == 5370L && poplar() == 2 && page(6)[26] and 1 == 0)
                save()
            }
        }
        for (rain in listOf(false, true)) {
            val cut = if (rain) 5520 else 5370
            val due = cut + if (rain) 1710 else 2280
            val cleared = detached(runner) { rt ->
                with(Field(rt, before)) {
                    repeat(cut - 5370) { step() }
                    check(tick() == cut.toLong() && (page(6)[26] and 1 != 0) == rain)
                    check(poplar() == 2 && page(1)[24] == 21 && stock() == 0)
                    grove(131)
                    check(poplar() == 1 && page(1)[24] == 20 && stock() == 2)
                    repeat(7200 - cut) { step() }
                    check(tick() == 7200L && page(6)[26] and 1 == 0 && poplar() == 1)
                    save()
                }
            }
            detached(runner) { rt ->
                with(Field(rt, cleared)) {
                    check(tick() == 7200L && page(6)[26] and 1 == 0)
                    repeat(due - 7200 - 1) { step() }
                    check(tick() == due - 1L && poplar() == 1 && 131 !in page(1).slice(3..6))
                    step()
                    check(tick() == due.toLong() && poplar() == 2 && 131 in page(1).slice(3..6)) {
                        "Tiny 50 poplar cut at $cut (rain=$rain) did not mature at $due"
                    }
                    val p = page(1)
                    check(stock() == 2 && p[8] == 10 && p[24] == 20 && p[25] == 0)
                }
            }
        }
        android.util.Log.i("Pathlight", "DEWFALL_JNI_PASS seed=50 poplar=170,7 dry=5370,7650 rain=5520,7230 cold=7200 moss=2")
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

    internal class Field(private val rt: EidolithNativeRuntime, bytes: ByteArray) {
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

        fun poplar(): Int {
            val tree = page(1)
            check(tree[15] == 170 && tree[16] == 7 && tree[18] == 12 && tree[25] == 0)
            return tree[17]
        }

        fun grove(verb: Int) {
            val offer = page(1)
            val rune = (3..6).first { offer[it] == verb } + 3
            check(act(offer[1], verb, rune) == 1)
            check(act(offer[1], verb, rune) == 0)
        }

        fun verifyGuide(state: IntArray, arrived: Boolean) {
            verifyYoung(state, 169, 7)
            val visit = checkNotNull(QuietVisit.read(state))
            check(visit.guidingRoot && visit.atRoot == arrived)
            val report = checkNotNull(FieldReading.read(page(FieldReading.PAGE),
                FieldFamily.read(page(106)), PlantingWindow.read(page(107)), visit))
            val deer = FieldStudy.sightings(report, null).single { it.kind == 26 }
            check(deer.marks and StudyAlbum.STUMP != 0L)
            check(deer.evidence.any { it.startsWith(if (arrived) "Waiting" else "Leading") })
        }

        fun stock(): Int {
            val stock = IntArray(6)
            check(rt.worldReadSnapshot(pose, stock, LongArray(4)) == 0)
            return stock[1]
        }

        fun tick(): Long {
            val snapshot = LongArray(4)
            check(rt.worldReadSnapshot(pose, IntArray(6), snapshot) == 0)
            return snapshot[0]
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

        fun verifyYoung(state: IntArray, nestX: Int = 164, nestY: Int = -14) {
            var seen = 0
            repeat(5) { n ->
                val rows = page(n, WLF1)
                for (j in 1 until rows.size step 9) {
                    if (rows[j + 5] and 0x10000 == 0) continue
                    check(rows[j] == state[6])
                    check(Math.floorDiv(rows[j + 1], 16) == state[8])
                    check(Math.floorDiv(rows[j + 2], 16) == state[9])
                    check(rows[j + 7] == nestX && rows[j + 8] == nestY)
                    seen++
                }
            }
            check(seen == 1)
        }
    }
}
