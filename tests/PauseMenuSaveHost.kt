// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

fun main() {
    val gate=PauseMenuSaveGate()
    val retired=checkNotNull(gate.begin())
    check(gate.begin()==null)
    gate.retire()
    check(!retired.claim() && !gate.complete(retired))

    val old=checkNotNull(gate.begin())
    val worker=Executors.newSingleThreadExecutor()
    try {
        check(worker.submit<Boolean>{old.claim()}.get(5,TimeUnit.SECONDS))
        check(!old.claim() && gate.begin()==null)
        gate.retire() // A committed write might still finish; it cannot answer a different modal.
        val replacement=checkNotNull(gate.begin())
        check(!gate.complete(old) && gate.begin()==null)
        check(replacement.claim() && gate.complete(replacement) && !gate.complete(replacement))
        check(gate.begin()!=null)
        gate.retire()
    } finally { worker.shutdownNow() }

    val expected=ByteArray(20_001){(it*37).toByte()}
    val committed=Files.createTempFile("eidolith-menu-save-", ".bin")
    try {
        Files.write(committed,expected)
        check(Files.newInputStream(committed).use { exactPauseSaveReadback(expected,it) })
        check(!exactPauseSaveReadback(expected,ByteArrayInputStream(expected.copyOf(expected.size-1))))
        check(!exactPauseSaveReadback(expected,ByteArrayInputStream(expected+0.toByte())))
        val wrong=expected.copyOf().also { it[18_000]=(it[18_000]+1).toByte() }
        check(!exactPauseSaveReadback(expected,ByteArrayInputStream(wrong)))
        // An unsuccessful or stale UI completion cannot invalidate what was already written.
        check(Files.readAllBytes(committed).contentEquals(expected))
    } finally { Files.deleteIfExists(committed) }
    println("EIDOLITH_PAUSE_MENU_SAVE_HOST_PASS: one claim, stale/replacement rejection, exact disk/mismatch/truncation/trailing data; no Android execution")
}
