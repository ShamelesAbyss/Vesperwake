// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.io.File

internal object FieldBestiaryChecks {
    private fun road(w:IntArray,session:Long=5)=WaterRoad(
        IntArray(28).apply {this[27]=0x54524c31},session,w,
        RootsPanel(0,IntArray(28).apply {this[0]=RootsPanel.QUERY;this[7]=100},IntArray(0),IntArray(0)))
    private fun report()=intArrayOf(0x53594e31,1,3,0,0,0,0,0,0,-1,-1,18).copyOf(28)
    private fun focus(kind:Int)=intArrayOf(0x574c4431,kind,-12,10,-1,1,0,12).copyOf(28)

    fun verify() {
        val empty=checkNotNull(FieldReading.read(report()))
        check(FieldStudy.sightings(empty,null).isEmpty())
        for(kind in 4..43) {
            val r=road(focus(kind))
            val s=FieldStudy.sightings(empty,r).single()
            check(s.kind==kind && s.name==localSpecies(kind))
        }
        val pair=focus(18).apply { this[5]=13;this[6]=16 }
        check(FieldStudy.sightings(empty,road(pair)).map {it.kind}==listOf(18,19))
        check(FieldStudy.sightings(empty,road(pair,0)).isEmpty())
        for((index,value) in listOf(0 to 0,1 to 3,1 to 44,2 to Int.MAX_VALUE,4 to 0,5 to 14,
            6 to -1,7 to 240,14 to 1,26 to 90))
            check(FieldStudy.sightings(empty,road(pair.copyOf().apply {this[index]=value})).isEmpty())
        val p=report().apply { this[19]=33;this[20]=26;this[21]=2;this[22]=1;this[24]=4 }
        val flight=FlightReading.read(intArrayOf(0x464c5431,1,20,8,9,-8,12,8,12,8,144,100,60,6).copyOf(28))
        val family=FieldFamily.read(intArrayOf(0x42524431,7,5,0,0,2,26,1,5,3,169,7,167,7,174,7,2704,104).copyOf(28))
        val b=intArrayOf(0x424e4431,118,6,0,2,2,26,0,164,-15).copyOf(28).apply {this[15]=20}
        fun observed()=FieldStudy.sightings(checkNotNull(FieldReading.read(p,family,null,QuietVisit.read(b),flight)),road(focus(26)))
        val snapshot=p.copyOf()
        val result=observed()
        check(result.map {it.kind}==listOf(26,20))
        check(result[0].evidence.size==3 && result[0].evidence.any { "Two quiet visits" in it })
        check(result[1].evidence.single().contains("Flight"))
        check(snapshot.contentEquals(p))
        b[2]=9; b[10]=166; b[11]=-14; b[12]=126; b[13]=2
        val tracking=observed()
        check(tracking[0].evidence.any { "Leading" in it })
        b[14]=1
        check(observed()[0].evidence.any { "Waiting" in it })
        b[6]=24
        check(observed()[0].marks and StudyAlbum.STUMP==0L)
        check(observed()[0].evidence.none { "visits" in it })
        p[20]=25
        check(observed().none { it.kind in 24..25 })
        check(FieldStudy.sightings(empty,road(focus(26))).single().evidence.size==1)
        val first=StudyAlbum.open(emptyMap<String,Long>(),result)
        check(first.pages.map {it.name}==result.map {it.name}.sorted())
        check(first.added.keys==setOf("26","20"))
        check(first.pages.first {it.kind==26}.marks and StudyAlbum.COMPANION!=0L)
        // Reopen against a different report. Preserve only confirmed facts,
        // never an old interaction, location of a nest or actionable quote.
        val led=StudyAlbum.open(first.added,tracking)
        check(led.added.keys==setOf("26"))
        val recall=StudyAlbum.open(first.added+led.added,emptyList())
        check(recall.pages.single { it.kind==26 }.evidence.any { "stump" in it && "166" !in it })
        check(first.pages.none { it.marks and StudyAlbum.STUMP!=0L })
        val offTrail=StudyAlbum.open(first.added,emptyList())
        check(offTrail.pages==first.pages && offTrail.added.isEmpty())
        val repeat=StudyAlbum.open(first.added,result)
        check(repeat.pages==first.pages && repeat.added.isEmpty())
        val allPlaces=(1..23).map(StudyAlbum::place)
        check(allPlaces.distinct().size==23 && StudyAlbum.place(0)==0L && StudyAlbum.place(24)==0L)
        val light=road(focus(26).apply { this[5]=12 })
        val lum=FieldStudy.sightings(empty,light).single()
        val fed=FieldStudy.sightings(empty,road(focus(26).apply {this[5]=11})).single()
        val after=StudyAlbum.open(first.added,listOf(lum.copy(marks=lum.marks or StudyAlbum.place(6)),
            fed.copy(marks=fed.marks or StudyAlbum.place(2))))
        val herb=after.pages.single {it.kind==26}.evidence.joinToString()
        check("Keeping its distance" in lum.evidence.single())
        check("It kept its distance" in herb && "Light kept" !in herb && "sprig" in herb && "quiet visits" in herb && "Vitrial" in herb && "Windgrass" in herb)
        check(after.added.keys==setOf("26"))
        val again=StudyAlbum.open(first.added+after.added,emptyList())
        check(again.pages==after.pages)
        // A saved ward has no source bit. Reopen a solitary historical bear sighting.
        val oldBear=StudyAlbum.open(mapOf("29" to (StudyAlbum.SEEN or (1L shl 35))),emptyList())
        val ward=oldBear.pages.single()
        check(ward.kind==29 && oldBear.added.isEmpty() && ward.marks==StudyAlbum.SEEN.or(StudyAlbum.pose(12)))
        check(ward.evidence.any { "It kept its distance" in it } && ward.evidence.none { "Light kept" in it })
        check(StudyAlbum.open(mapOf("26" to -1L, "20" to true,"18" to 1L, "44" to StudyAlbum.SEEN),emptyList()).pages.isEmpty())
        val all=(4..43).flatMap { FieldStudy.sightings(empty,road(focus(it))) }
        check(StudyAlbum.open(first.added,all).pages.size==40)
        check(StudyAlbum.open(first.added,all.reversed()).pages==StudyAlbum.open(first.added,all).pages)
        println("ALBUM_PASS 40 species, 23 places, repeated surveys, unions, invalid words and absent wildlife")
        println("BESTIARY_PASS 40 focus IDs, reed pair, flight, forage, nest, mismatched visits, de-duplication and stale frames")
    }

    @JvmStatic fun main(args:Array<String>) {
        verify()
        val bytes=File("app/src/main/assets",StudyClip.ASSET).readBytes()
        check(bytes.size<=240168)
        var total=0
        var peak=0
        for(id in 4..43) {
            val clip=checkNotNull(StudyClip.read(id){bytes.inputStream()})
            check(clip.contact in 1..clip.height)
            var start=0
            for((i,frame) in clip.frames.withIndex()) {
                check(clip.index(start.toLong())==i && clip.index(frame.until-1L)==i)
                check(frame.pixels.any { it ushr 24 > 128 })
                check(frame.pixels.size==frame.width*frame.height)
                check(-frame.ox>=clip.left && frame.width-frame.ox<=clip.left+clip.width)
                check(-frame.oy>=clip.top && frame.height-frame.oy<=clip.top+clip.height)
                start=frame.until
                total++
            }
            check(clip.index(clip.period.toLong())==0 && clip.index(-1L)==0)
            check(clip.frames.drop(1).any { !it.pixels.contentEquals(clip.frames.first().pixels) })
            peak=maxOf(peak,clip.frames.sumOf { it.pixels.size*4 })
        }
        for(kind in listOf(-1,3,44,Int.MAX_VALUE))check(StudyClip.read(kind){error("bad ID attempted a read")}==null)
        for(size in listOf(0,2,168,bytes.size-1))check(StudyClip.read(43){bytes.copyOf(size).inputStream()}==null)
        for(at in listOf(0,4,170,bytes.lastIndex)) {
            val corrupt=bytes.clone().apply { this[at]=(this[at].toInt() xor 1).toByte() }
            check(StudyClip.read(if(at==bytes.lastIndex)43 else 4){corrupt.inputStream()}==null)
        }
        println("STUDY_CLIPS_PASS $total timed frames, peak $peak pixel bytes per species, clipped and corrupt data rejected")
    }
}
