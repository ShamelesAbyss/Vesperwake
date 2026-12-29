package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.zip.CRC32

private fun checkSkyExchange() {
    val layers=SkyExchange()
    layers.reset(5)
    repeat(200) { layers.advance(5,5,0,1.0) }
    check(layers.starts==0)
    repeat(10) { layers.advance(5,3,27,1.0) }
    check(layers.lower==5 && layers.upper==3 && layers.weight==.27)
    repeat(400) {
        val before=layers.weight
        if(it%2==0) layers.advance(3,5,48,1.0)
        else layers.advance(5,3,48,1.0)
        check(kotlin.math.abs(layers.weight-before)<.05001)
    }
    check(layers.starts==1)
    repeat(20) { layers.advance(5,5,0,1.0) }
    check(layers.lower==5 && layers.upper==5 && layers.weight==0.0)
    repeat(20) { layers.advance(3,3,0,1.0) }
    check(layers.lower==3 && layers.starts==2)
    repeat(12) { layers.advance(3,5,47,1.0) }
    repeat(60) { layers.advance(35,37,30,1.0) }
    check(layers.lower==35 && layers.upper==37 && layers.weight==.3)
    layers.reset(7)
    layers.advance(8,7,42,Double.NaN)
    check(layers.starts==0 && layers.weight==0.0)
}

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

private fun checkGroveReturns() {
    val strips=GroveWindow()
    var pages=0
    fun view(foot:Int,x:Int=0,id:Long=9,stamp:Int=3,edit:Int=4,width:Int=78,offset:Int=0):IntArray {
        val base=Math.floorDiv(x,4)*4
        val left=x-width/2+offset
        val words=checkNotNull(strips.read(id,left,width,intArrayOf(base,foot,stamp,0,edit,0)){ page,out,i ->
            check(page in 128..191)
            pages++
            for(j in 0..3){
                val pos=i+j*7
                out[pos]=base+(page-160)*4+j
                out[pos+1]=foot
                out[pos+2]=stamp
                out[pos+3]=edit
                out[pos+4]=id.toInt()
            }
            true
        })
        check(words.size<=256*7 && words.first()<=left-16 && words[words.size-7]>=left+width+15)
        for(i in words.indices step 7){
            check(words[i]==words[0]+i/7 && words[i+1]==foot && words[i+2]==stamp)
            check(words[i+3]==edit && words[i+4]==id.toInt())
        }
        return words
    }
    val first=view(0)
    val snapshot=first.copyOf()
    for(y in 1..5)view(y)
    val cold=pages
    repeat(100){
        for(y in 0..5)view(y)
        for(y in 4 downTo 0)view(y)
    }
    check(pages==cold && first===view(0))
    // A seventh elevation evicts the least recently visited strip.
    view(6)
    val before=pages
    view(5)
    check(pages>before)
    for(x in (-140..140)+(139 downTo -140))view(Math.floorMod(x,5),x)
    val retained=view(1)
    check(strips.read(9,-39,78,intArrayOf(0,1,5,0,4,0)){ _,_,_ -> false }==null)
    check(retained===view(1))
    view(2,stamp=5)
    view(1,stamp=5)
    view(2,stamp=5,edit=6)
    view(1,stamp=5,edit=6)
    view(2,id=10,stamp=5,edit=6)
    view(1,id=10,stamp=5,edit=6)
    view(2,x=4,width=128,offset=43)
    view(2,x=-4,width=128,offset=-43)
    check(first.contentEquals(snapshot))
    println("GROVE_RETURNS_PASS coldPages=$cold warmPages=0 samples=1100")
}

private fun checkExpandingSlots() {
    val path=Files.createTempDirectory("vesper-library")
    try {
        fun reopen()=SlotDirectory(path)
        check(reopen().slots()==WorldSlot.entries)
        val oldNames=listOf("LEGACY","ONE","TWO","THREE","FOUR","FIVE","SIX")
        check(WorldSlot.entries.map { it.name }==oldNames)
        for(i in oldNames.indices) check(WorldSlot.remembered(oldNames[i])==WorldSlot.entries[i])
        for(invalid in listOf(null,"","SLOT_1","SLOT_0","SLOT_07","SLOT_+7","SLOT_-1","SLOT_7/../","SLOT_2147483648"))
            check(WorldSlot.remembered(invalid)==null)
        val preserved=mutableMapOf<WorldSlot,ByteArray>()
        for(n in 1..32) {
            val slot=reopen().vacantSlots().first()
            check(slot==WorldSlot.numbered(n) && WorldSlot.remembered(slot.name)==slot)
            val seed=if(n==7 || n==8) Long.MIN_VALUE else (-n).toLong()
            check(reopen().createWithReceipt(slot,seed.toString()).status==WorldCreationStatus.CREATED)
            preserved[slot]=Files.readAllBytes(path.resolve(slot.basename))
        }
        val first=WorldSlot.numbered(7)
        val before=preserved.getValue(first)
        val preview=checkNotNull(reopen().previewPortableExport(first))
        val copy=WorldSlot.numbered(33)
        check(reopen().duplicateClassic(preview,copy))
        check(!reopen().duplicateClassic(preview,copy))
        val changed=Sandbox.decode(before).apply { repeat(40){tick()} }.encode()
        check(reopen().commitCurrent(first,before,changed))
        check(!reopen().commitCurrent(first,before,before))
        check(!reopen().duplicateClassic(preview,WorldSlot.numbered(34)))
        check(reopen().open(first).world?.clockTicks==40L)
        check(reopen().open(copy).world?.clockTicks==0L)
        check(reopen().storageBytes(first)==(before.size+changed.size).toLong())
        val sevenFile=path.resolve(first.basename)
        Files.write(sevenFile,byteArrayOf(1,2))
        check(reopen().open(first).state==SlotState.READ_ONLY)
        check(reopen().open(first).seed==Long.MIN_VALUE)
        check(!reopen().duplicateClassic(preview,WorldSlot.numbered(34)))
        for((i,suffix) in listOf(".new",".bak",".verified","").withIndex()) {
            val slot=WorldSlot.numbered(34+i)
            val file=path.resolve(slot.basename+suffix)
            Files.write(file,if(i==3)byteArrayOf(7) else before)
            check(slot in reopen().slots() && slot !in reopen().vacantSlots())
            check(reopen().createWithReceipt(slot,"12").status==WorldCreationStatus.NOT_CREATED)
            val expect=listOf(SlotState.INTERRUPTED,SlotState.READ_ONLY,SlotState.READ_ONLY,SlotState.DAMAGED)
            check(reopen().open(slot).state==expect[i])
        }
        val huge=WorldSlot.numbered(Int.MAX_VALUE)
        Files.write(path.resolve(huge.basename+".bak"),before)
        for(invalid in listOf("038.bin","38.bin.new.tmp","38.bin.foo","2147483648.bin","38.bin.verified.extra"))
            Files.write(path.resolve("vesperwake-world-slot-$invalid"),byteArrayOf(9))
        check(reopen().vacantSlots()==listOf(WorldSlot.numbered(38)))
        check(reopen().slots().let { it.size==40 && it.last()==huge })
        for((slot,bytes) in preserved) if(slot!=first)
            check(Files.readAllBytes(path.resolve(slot.basename)).contentEquals(bytes))
    } finally {
        Files.newDirectoryStream(path).use { files -> files.forEach { Files.delete(it) } }
        Files.delete(path)
    }
}

fun checkWorldSlots() {
    checkExpandingSlots()
    checkGroveReturns()
    checkSkyExchange()
    checkGroveWindow()
    for(unit in listOf(8f,16f,32f,59.5f)) {
        val q=checkNotNull(WorldPoint.project(470f-2*unit,370f+unit,470f,370f,-.25,7.5,unit))
        check(q.column == -3 && q.row == 8)
        check(WorldPoint.project(970f-unit,480f,970f,480f,-1.25,8.5,unit)==q)
    }
    val rock={x:Int,y:Int->if(x==2 && y in 0..1)Tile.STONE else Tile.AIR}
    check(ToolRay.exact(.5,1.0,WorldPoint(2.2,1.3),true,rock)==ToolRay.Cell(2,1))
    check(ToolRay.exact(.5,1.0,WorldPoint(3.2,1.3),false,rock)==null)
    check(ToolRay.exact(.5,1.0,WorldPoint(1.2,1.3),false,rock)==ToolRay.Cell(1,1))
    check(ToolRay.exact(.5,1.0,WorldPoint(7.0,1.0),false,rock)==null)
    check(ToolRay.passage(.5,1.0,1.0,0.0,1.0,rock)==ToolRay.Cell(2,0))
    check(ToolRay.passage(.5,1.0,1.0,0.0,1.0){x,y->if(y==0)Tile.AIR else rock(x,y)}==ToolRay.Cell(2,1))
    val absent=SaveCandidate(false,null)
    val noFiles=SlotFiles(absent,absent,false)
    for(w in listOf(240,280,320,360,390,480,600,654,790,980,1250))
        for(d in listOf(1f,1.35f,2.625f,3f)) for(lower in listOf(false,true))
            for(mirror in listOf(false,true)) for(scale in listOf(100,120,135)) {
                val spec=nightLayout((w*d).toInt(),(680*d).toInt(),d,lower,mirror,scale)
                val min=kotlin.math.ceil(48*d).toInt()
                val swap=spec.swapActions(5,6)
                check(swap.boxes[5]==spec.boxes[6] && swap.swapActions(5,6)==spec)
                check(spec.restore(swap.record(),min)==swap)
                check(spec.restore("0,0,garbage",min)==spec)
                val target=spec.boxes[4]
                check(spec.adjusted(7,target.x+target.w/2,target.y+target.h/2,min,min)==spec)
                val custom=swap.adjusted(7,spec.width/2,spec.height*2/5,2*min,min)
                check(custom.boxes[7].h==min*2 && spec.restore(custom.record(),min)==custom) { "Edit round trip $w $d $scale $mirror $lower $custom" }
                for(layout in listOf(spec,custom,swap)){
                    val fit=layout.duelPlates()
                    check(fit===layout.duelPlates())
                    val changed=layout.copy()
                    check(fit!==changed.duelPlates() && fit==changed.duelPlates())
                    val bands=listOfNotNull(fit.boss,fit.life,fit.cue)
                    check(fit.boss!=null && fit.cue!=null) { "missing hunt band on $layout" }
                    for((n,box) in bands.withIndex()){
                        check(box.x>=0 && box.x+box.w<=layout.width && box.y+box.h<=layout.height)
                        check(layout.boxes.none(box::overlaps) && bands.take(n).none(box::overlaps))
                    }
                }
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
