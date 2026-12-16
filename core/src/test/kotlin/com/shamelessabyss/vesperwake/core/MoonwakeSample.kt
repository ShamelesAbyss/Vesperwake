package com.shamelessabyss.vesperwake.core

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/** Offline sample of the original generator; no SoundPool, permissions or captured audio. */
fun main(args:Array<String>) {
    require(args.size==2) { "Usage: MoonwakeSample <theme> <new-output.wav>" }
    val cue=Moonwake.valueOf(args[0])
    val target=Path.of(args[1])
    require(target.fileName.toString().endsWith(".wav"))
    Files.write(target,MoonwakeSynthesis.encode(cue),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)
}
