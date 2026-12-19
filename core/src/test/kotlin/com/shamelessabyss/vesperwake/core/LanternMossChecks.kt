// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/** The same transparent overlay feeds the CPU painter and the uploaded tile bank. */
fun checkLanternMoss() {
    val side=PrismaAtlas.TILE_PIXELS
    val shapes=mutableSetOf<List<Int>>()
    val densities=mutableSetOf<Int>()
    for(variant in 0 until EidolithMoss.VARIANTS) {
        val pixels=EidolithMoss.pixels(variant)
        check(pixels.size==side*side)
        val strokes=pixels.indices.filter { pixels[it]!=0 }
        check(strokes.size in 16..60)
        check(shapes.add(strokes))
        for(i in strokes) {
            val x=i%side
            val y=i/side
            check(x in 2 until side-2 && y in 2 until side/2)
            check(pixels[i] ushr 24==255)
        }
        // Trace each bright spore down to a root through touching paint.
        val tips=strokes.filter { pixels[it]==0xfff3e4b9.toInt() }
        densities.add(tips.size)
        for(tip in tips) {
            var row=setOf(tip)
            while(row.isNotEmpty() && row.first()/side<9) {
                row=row.flatMap { at -> (-1..1).map { at+side+it } }
                    .filter { pixels[it]!=0 }.toSet()
            }
            check(row.isNotEmpty())
        }
        val again=EidolithMoss.pixels(variant)
        check(pixels.contentEquals(again))
        pixels.fill(0)
        check(again.contentEquals(EidolithMoss.pixels(variant)))
    }
    check(densities==setOf(1,2,3))
    println("PASS lantern moss density, root continuity, seam margins and deterministic pixels")
}
