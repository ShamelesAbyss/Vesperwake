package com.shamelessabyss.vesperwake.core

import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.ExecutionException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

// NTFS may deny atomic replacement while an existing reader has a handle.
// Probe this exact directory independently. Never accept an arbitrary failure
// from the publisher, or weaken the old/new snapshot check where supported.
private fun blocksOpenReplacement(folder:Path):Boolean {
    if(folder.fileSystem.separator!="\\") return false
    val current=Files.write(folder.resolve("current"),byteArrayOf(1))
    val pending=Files.write(folder.resolve("pending"),byteArrayOf(2))
    val blocked=Files.newInputStream(current).use { reader ->
        val denied=try {
            Files.move(pending,current,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            false
        } catch (_: AccessDeniedException) { true }
        check(reader.read()==1 && reader.read()==-1)
        denied
    }
    if(blocked) {
        check(Files.readAllBytes(current).contentEquals(byteArrayOf(1)))
        Files.move(pending,current,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
    }
    check(Files.readAllBytes(current).contentEquals(byteArrayOf(2)))
    return blocked
}

fun checkAtomicCueCache() {
    val folder=Files.createTempDirectory("vesper-test-cue-")
    val threads=Executors.newSingleThreadExecutor()
    val ready=CountDownLatch(1)
    val proceed=CountDownLatch(1)
    try {
        val name="vesper-glass-v1-PLACE.wav"
        val old=ChimeSynthesis.encode(GlassCue.PLACE)
        val next=ChimeSynthesis.encode(GlassCue.ECHO)
        val target=AtomicCueCache.publish(folder,name,old)
        check(AtomicCueCache.publish(folder,name,old) { error("Valid cache was rewritten") }==target)
        val blocked=blocksOpenReplacement(folder)
        Files.newInputStream(target).use { previouslyOpened ->
            val write=threads.submit<java.nio.file.Path> {
                AtomicCueCache.publish(folder,name,next) {
                    ready.countDown()
                    check(proceed.await(5,TimeUnit.SECONDS))
                }
            }
            check(ready.await(5,TimeUnit.SECONDS))
            check(Files.readAllBytes(target).contentEquals(old))
            proceed.countDown()
            if(blocked) {
                val failure=try {
                    write.get(5,TimeUnit.SECONDS)
                    error("Open replacement unexpectedly succeeded")
                } catch (e:ExecutionException) { e.cause }
                check(failure is AccessDeniedException && failure.otherFile==target.toString())
                check(Files.readAllBytes(target).contentEquals(old))
                check(Files.list(folder).use { entries -> entries.noneMatch { it.fileName.toString().endsWith(".part") } })
            } else {
                check(write.get(5,TimeUnit.SECONDS)==target)
                check(Files.readAllBytes(target).contentEquals(next))
            }
            check(previouslyOpened.readAllBytes().contentEquals(old))
        }
        if(blocked) {
            check(AtomicCueCache.publish(folder,name,next)==target)
            check(Files.readAllBytes(target).contentEquals(next))
            println("OPEN_CUE_LOCK_PASS denied atomically, retained old bytes and published after close")
        }
        check(runCatching { AtomicCueCache.publish(folder,name,old) { throw IOException("deliberate pre-rename failure") } }
            .exceptionOrNull() is IOException)
        check(Files.readAllBytes(target).contentEquals(next))
        val occupied=Files.createDirectory(folder.resolve("vesper-glass-v1-DIRECTORY.wav"))
        val marker=Files.write(occupied.resolve("keep"),old)
        check(runCatching { AtomicCueCache.publish(folder,occupied.fileName.toString(),next) }.exceptionOrNull() is IOException)
        check(Files.readAllBytes(marker).contentEquals(old))
        check(runCatching { AtomicCueCache.publish(folder,"../outside.wav",old) }.exceptionOrNull() is IllegalArgumentException)
        check(runCatching { AtomicCueCache.publish(folder,name,ByteArray(176_446)) }.exceptionOrNull() is IllegalArgumentException)
        check(runCatching { AtomicCueCache.publish(folder,name,old.copyOf().apply { this[4]=0 }) }.exceptionOrNull() is IllegalArgumentException)
        check(runCatching { AtomicCueCache.publish(folder,name,old.copyOf().apply { this[22]=2 }) }.exceptionOrNull() is IllegalArgumentException)
        val rain=MoonwakeSynthesis.encode(Moonwake.RAIN)
        check(Files.readAllBytes(AtomicCueCache.publish(folder,"vesper-moonwake-v1-RAIN.wav",rain)).contentEquals(rain))
        check(Files.list(folder).use { names -> names.noneMatch { it.fileName.toString().endsWith(".part") } })
        println("ATOMIC_CUE_CACHE_PASS readers saw complete old/new, verified failure kept prior bytes, no partial temp retained")
    } finally {
        proceed.countDown()
        threads.shutdownNow()
        threads.awaitTermination(5,TimeUnit.SECONDS)
        folder.toFile().deleteRecursively()
    }
}
