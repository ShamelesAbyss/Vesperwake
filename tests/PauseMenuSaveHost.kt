// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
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

    // A backgrounded sheet may report "not verified" while a claimed worker still finishes writing.
    val disk=Files.createTempFile("eidolith-menu-inflight-", ".bin")
    val work=Executors.newSingleThreadExecutor()
    val started=CountDownLatch(1)
    val allowCommit=CountDownLatch(1)
    try {
        val previous=checkNotNull(gate.begin())
        val future=work.submit<Boolean> {
            check(previous.claim())
            started.countDown()
            check(allowCommit.await(5,TimeUnit.SECONDS))
            Files.write(disk,byteArrayOf(10,20,30))
            true
        }
        check(started.await(5,TimeUnit.SECONDS))
        gate.retire() // The live UI now receives "not verified", not a disk roll-back assertion.
        val current=checkNotNull(gate.begin())
        allowCommit.countDown()
        check(future.get(5,TimeUnit.SECONDS))
        check(Files.readAllBytes(disk).contentEquals(byteArrayOf(10,20,30)))
        check(!gate.complete(previous) && gate.begin()==null)
        check(current.claim() && gate.complete(current))
    } finally {
        allowCommit.countDown()
        work.shutdownNow()
        Files.deleteIfExists(disk)
    }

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
