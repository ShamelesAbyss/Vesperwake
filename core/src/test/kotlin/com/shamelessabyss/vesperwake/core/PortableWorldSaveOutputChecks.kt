package com.shamelessabyss.vesperwake.core

import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.concurrent.CancellationException

fun checkPortableWorldSaveOutput() {
    val file=Files.createTempFile("vw-save-copy-safe-",".vwse")
    val envelope=PortableWorldSave.encode(Sandbox.begin(87).encode())
    val output=PortableWorldSaveOutput
    fun <T> open(work:(FileChannel)->T)=FileChannel.open(file,StandardOpenOption.WRITE).use(work)
    try {
        val existing=byteArrayOf(8,7,6)
        Files.write(file,existing)
        check(open { output.writeEmpty(it,3,envelope) }==PortableWorldSaveOutput.Result.NONEMPTY)
        check(open { output.writeEmpty(it,0,envelope) }==PortableWorldSaveOutput.Result.NONEMPTY)
        check(Files.readAllBytes(file).contentEquals(existing))
        Files.write(file,ByteArray(0))
        check(open { output.writeEmpty(it,-1,envelope) }==PortableWorldSaveOutput.Result.UNKNOWN_LENGTH)
        check(open { it.position(1); output.writeEmpty(it,0,envelope) }==PortableWorldSaveOutput.Result.UNKNOWN_LENGTH)
        check(runCatching { open { output.writeEmpty(it,0,envelope) { true } } }.exceptionOrNull() is CancellationException)
        check(Files.size(file)==0L)
        check(open { output.writeEmpty(it,0,envelope) }==PortableWorldSaveOutput.Result.WRITTEN)
        check(Files.readAllBytes(file).contentEquals(envelope) && PortableWorldSave.decode(envelope).seed==87L)
        println("PORTABLE_SAVE_EMPTY_ONLY_PASS: exact empty write, populated and spoofed size refused, canceled/ambiguous target unchanged")
    } finally {
        Files.deleteIfExists(file)
    }
}
