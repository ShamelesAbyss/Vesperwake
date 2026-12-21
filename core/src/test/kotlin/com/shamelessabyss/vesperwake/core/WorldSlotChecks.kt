package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.zip.CRC32

private fun checkGroveWindow() {
    for(width in listOf(20,43,74,78,128)) {
        val strips=GroveWindow()
        var reads=0
        var last=IntArray(0)
        for(x in (-92..95)+(94 downTo -92)) {
            val base=Math.floorDiv(x,4)*4
            val key=intArrayOf(base,4,2,0,4,0)
            val left=x-width/2+(if(x>0)7 else -7)
            val view=checkNotNull(strips.read(9,left,width,key) { id,out,index ->
                check(id in 128..191)
                reads++
                for(j in 0..3)out[index+j*7]=base+(id-160)*4+j
                true
            })
            check(view.first()<=left-16 && view[view.size-7]>=left+width+15)
            for(i in view.indices step 7)check(view[i]==view.first()+i/7)
            check(strips.read(9,left,width,key) { _,_,_ -> error("idle resampled") }===view)
            if(last.isNotEmpty() && last!==view)check(last[7]==last[0]+1)
            last=view
        }
        check(reads<210)
        // Failed fills never publish a partially empty view. Session and edits invalidate.
        val key=intArrayOf(-92,4,2,0,5,0)
        check(strips.read(9,-92-width/2,width,key) { _,_,_ -> false }==null)
        check(strips.read(10,-92-width/2,width,key) { _,_,_ -> false }==null)
        check(last[7]==last[0]+1)
    }
}

fun checkWorldSlots() {
    checkGroveWindow()
    val absent=SaveCandidate(false,null)
    val noFiles=SlotFiles(absent,absent,false)
    for(w in listOf(240,280,320,360,390,480,600,654,790,980,1250))
        for(d in listOf(1f,1.35f,2.625f,3f)) for(lower in listOf(false,true))
            for(mirror in listOf(false,true)) for(scale in listOf(100,120,135)) {
                val spec=nightLayout((w*d).toInt(),(680*d).toInt(),d,lower,mirror,scale)
                for((i,a) in spec.boxes.withIndex()) {
                    check(a.x>=0 && a.y>=0 && a.x+a.w<=spec.width && a.y+a.h<=spec.height)
                    check(a.w>=48*d && a.h>=48*d)
                    for(b in spec.boxes.take(i)) check(a.x+a.w<=b.x || b.x+b.w<=a.x || a.y+a.h<=b.y || b.y+b.h<=a.y)
                }
            }
    check(WorldSlot.entries.map { it.basename }.toSet().size==7)
    check(WorldSlot.entries.drop(1).map { it.basename } == (1..6).map { "vesperwake-world-slot-$it.bin" })
    check(WorldSlot.LEGACY.basename=="vesperwake-world-v1.bin")
    check(WorldSlot.entries.all { '/' !in it.basename && '\\' !in it.basename })
    check(WorldSlots.parseSeed("-9223372036854775808")==Long.MIN_VALUE)
    check(WorldSlots.parseSeed("+9223372036854775807")==Long.MAX_VALUE)
    for(s in listOf("", "+", "--1", " 1", "1\n", "1e3","0xFF","١","9223372036854775808","-9223372036854775809"))
        check(WorldSlots.parseSeed(s)==null)
    check(WorldSlots.draft(WorldSlot.LEGACY,noFiles,"19")==null)
    val seed=-525L
    val specimen=Sandbox.begin(seed).encode()
    for(version in 1..3) {
        val fixture=when(version) { 1 -> specimen.copyOf(specimen.size-9); 2 -> specimen.copyOf(specimen.size-1); else -> specimen.clone() }
        val b=ByteBuffer.wrap(fixture); b.putInt(4,version)
        val crc=CRC32().apply { update(fixture,0,fixture.size-4) }
        b.putInt(fixture.size-4,crc.value.toInt())
        val before=fixture.clone()
        val existing=SlotFiles(SaveCandidate(true,fixture),absent,false)
        val found=WorldSlots.inspect(WorldSlot.ONE,existing)
        check(found.seed==seed && found.state==SlotState.READY && found.mayAutosave)
        check(WorldSlots.draft(WorldSlot.ONE,existing,"999")==null && before.contentEquals(fixture))
    }
    val root=Files.createTempDirectory("vesper-slot-test-")
    try {
        val slots=SlotDirectory(root)
        val legacy=root.resolve(WorldSlot.LEGACY.basename)
        Files.write(legacy,specimen)
        check(slots.create(WorldSlot.LEGACY,"99").seed==seed)
        check(slots.create(WorldSlot.ONE,"131").seed==131L)
        check(slots.create(WorldSlot.TWO,Long.MIN_VALUE.toString()).seed==Long.MIN_VALUE)
        check(slots.create(WorldSlot.THREE,"941").seed==941L)
        val one=root.resolve(WorldSlot.ONE.basename)
        val first=Files.readAllBytes(one)
        check(slots.create(WorldSlot.ONE,"999").seed==131L && first.contentEquals(Files.readAllBytes(one)))
        check(specimen.contentEquals(Files.readAllBytes(legacy)))
        val backup=root.resolve(WorldSlot.ONE.basename+".bak")
        Files.write(backup,first)
        val corrupt=first.clone().also { it[11]=(it[11].toInt() xor 4).toByte() }
        Files.write(one,corrupt)
        val recovery=slots.open(WorldSlot.ONE)
        check(recovery.seed==131L && recovery.state==SlotState.READ_ONLY && !recovery.mayAutosave)
        check(slots.create(WorldSlot.ONE,"833").seed==131L && corrupt.contentEquals(Files.readAllBytes(one)))
        val three=root.resolve(WorldSlot.THREE.basename)
        val uncommitted=root.resolve(WorldSlot.THREE.basename+".new")
        val previous=Files.readAllBytes(three)
        Files.write(uncommitted,byteArrayOf(1,2,3))
        check(slots.open(WorldSlot.THREE).state==SlotState.READ_ONLY)
        check(slots.create(WorldSlot.THREE,"1").seed==941L)
        check(Files.readAllBytes(uncommitted).contentEquals(byteArrayOf(1,2,3)))
        check(Files.readAllBytes(three).contentEquals(previous))
        // A separate directory witnesses start-only, partial, and fully written crash boundaries.
        val interrupted=Files.createDirectory(root.resolve("interruptions"))
        try {
            val probes=SlotDirectory(interrupted)
            val primary=interrupted.resolve(WorldSlot.TWO.basename)
            val stage=interrupted.resolve(WorldSlot.TWO.basename+".new")
            val good=Sandbox.begin(313L).encode()
            Files.write(stage,good)
            check(probes.open(WorldSlot.TWO).state==SlotState.INTERRUPTED)
            Files.write(primary,byteArrayOf())
            check(probes.create(WorldSlot.TWO,"17").state==SlotState.DAMAGED && Files.size(primary)==0L)
            Files.write(primary,good.copyOf(7))
            check(probes.create(WorldSlot.TWO,"17").state==SlotState.DAMAGED && Files.size(primary)==7L)
            Files.write(primary,good)
            check(probes.create(WorldSlot.TWO,"17").state==SlotState.READ_ONLY)
            check(Files.readAllBytes(stage).contentEquals(good) && Files.readAllBytes(primary).contentEquals(good))
            Files.delete(stage)
            check(probes.open(WorldSlot.TWO).state==SlotState.READY && probes.open(WorldSlot.TWO).seed==313L)
        } finally {
            Files.newDirectoryStream(interrupted).use { it.forEach { child -> Files.deleteIfExists(child) } }
            Files.deleteIfExists(interrupted)
        }
    } finally {
        Files.newDirectoryStream(root).use { it.forEach { child -> Files.deleteIfExists(child) } }
        Files.deleteIfExists(root)
    }
    println("World slots: exact signed seeds, v1-v3 read, no-replace publication and damaged/save preservation passed")
}
