package com.shamelessabyss.vesperwake.core

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.security.MessageDigest

/** Offline evidence illustration from the same bounded geometry used by the preview survey. */
fun main(args:Array<String>) {
    require(args.size==1) { "Usage: TinyGalleryWitnessSvg <new-output.svg>" }
    val output=Path.of(args.single())
    require(output.fileName.toString().endsWith(".svg"))
    val desc=LivingWorldDescriptor(LivingWorldDescriptor.Size.TINY,3L)
    val plan=LivingWorldPlan(desc,galleryVersion=RegionCaves.VERSION)
    val inspected=plan.surveyGallery(96)
    check(inspected is GalleryEntranceSurvey.Preview.Surveyed)
    val survey=inspected.report
    val box=checkNotNull(survey.box)
    val start=checkNotNull(survey.start)
    val ore=checkNotNull(survey.ore)
    val witness=checkNotNull(survey.witness)
    check(box==TrailAccessWitness.Box(142,0,41,33) && start==TrailAccessWitness.Cell(180,4) && ore==TrailAccessWitness.Cell(143,24))
    check(witness.verdict==TrailAccessWitness.Verdict.GEOMETRIC_ROUND_TRIP &&
        witness.outbound.size==38 && witness.outbound==witness.returnLeg.asReversed())
    val cells=ByteArray(box.width*box.height){i->plan.tile(box.left+i%box.width,box.top+i/box.width).stratum.ordinal.toByte()}
    val hash=MessageDigest.getInstance("SHA-256").digest(cells).joinToString(""){"%02x".format(it.toInt() and 255)}
    check(cells.size==1353 && hash=="8bc26cfff5fed8e388eaaddf70b980a88ef428ccb4fab1994c9c29712e25e0c9")
    val face=witness.outbound.last()
    val u=12; val left=53; val top=102
    fun sx(x:Int)=left+(x-box.left)*u+u/2
    fun sy(y:Int)=top+(y-box.top)*u+u/2
    val palette=mapOf(RegionBlueprint.Stratum.AIR to "#191629",RegionBlueprint.Stratum.SILT to "#64506c",
        RegionBlueprint.Stratum.BEDROCK to "#302645",RegionBlueprint.Stratum.GLASS_SHELF to "#755eaa",
        RegionBlueprint.Stratum.LUMEN_POCKET to "#e1a870")
    val svg=buildString {
        fun line(s:String){append(s).append('\n')}
        fun text(x:Int,y:Int,n:Int,s:String){
            line("""<text x="$x" y="$y" fill="#e4d8ef" font-family="monospace" font-size="$n">$s</text>""")
        }
        fun dot(p:TrailAccessWitness.Cell,r:Int,color:String,extras:String=""){
            line("""<circle cx="${sx(p.x)}" cy="${sy(p.y)}" r="$r" fill="$color" $extras/>""")
        }
        line("""<svg xmlns="http://www.w3.org/2000/svg" width="598" height="626" viewBox="0 0 598 626" role="img" aria-label="Tiny seed 3 developer geology witness; not a gameplay map">""")
        line("<desc>Exact preview cell geometry and a reversible short-step graph witness, not a movement or mining test.</desc>")
        line("""<rect width="598" height="626" fill="#100d1a"/>""")
        text(53,34,23,"MIRRORED GALLERY")
        text(53,57,13,"Vesperwake / Tiny seed 3 / preview geometry only")
        text(53,77,12,"${cells.size} sampled cells; SHA-256 ${hash.take(12)}&#x2026;")
        for(i in cells.indices) {
            val x=left+i%box.width*u; val y=top+i/box.width*u
            val fill=palette.getValue(RegionBlueprint.Stratum.entries[cells[i].toInt()])
            line("""<rect x="$x" y="$y" width="$u" height="$u" fill="$fill" data-cell="$i"/>""")
        }
        for(x in listOf(142,152,162,172,182)) text(sx(x)-10,97,11,x.toString())
        for(y in listOf(0,8,16,24,32)) text(26,sy(y)+4,11,y.toString())
        val points=witness.outbound.joinToString(" "){"${sx(it.x)},${sy(it.y)}"}
        for((ink,width) in listOf("#110c1a" to 8,"#bcf1e7" to 3))
            line("""<polyline points="$points" fill="none" stroke="$ink" stroke-width="$width" stroke-linecap="round" stroke-linejoin="round"/>""")
        dot(start,6,"#191629","stroke=\"#bcf1e7\" stroke-width=\"2\"")
        dot(face,4,"#bcf1e7")
        line("""<rect x="${sx(ore.x)-5}" y="${sy(ore.y)-5}" width="10" height="10" fill="none" stroke="#fff0c6" stroke-width="2"/>""")
        text(53,523,12,"Ring: start (${start.x},${start.y})   Dot: face (${face.x},${face.y})")
        text(53,544,12,"Square: Lumen pocket (${ore.x},${ore.y}), adjacent to the face")
        text(53,567,12,"Centerline: ${witness.outbound.size-1} geometry steps each way, same trace")
        text(53,590,12,"Level-only check failed; no traversal or mining claimed")
        line("</svg>")
    }
    Files.writeString(output,svg,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)
    println("TINY_GALLERY_SVG_PASS: ${cells.size} preview cells, ${witness.outbound.size-1} steps each way; not gameplay")
}
