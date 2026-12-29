// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Two chased arrows framing the live pack badge. Inked once when the deck is built. */
internal object CycleToolArt {
    const val SIZE=AureliaActionArt.SIZE
    const val BADGE_INSET=.25f

    // A half turn gives the amber return stroke exactly the same weight as the jade one.
    private val arrow=arrayOf(
        ".......................###..........",
        ".......................#WW##........",
        "...........#############WLLL##......",
        "........###LLLWWWWLLLLLLLWLLLL##....",
        "......##LWWLLLLLLMMMMMMMMLLLLLLM#...",
        ".....#LWLLMMMMMMMMMMMMMMMMMMMMMMD#..",
        "....#LWLMMDDDDDDDDDDDDDDMMMMMMMD#...",
        "....#WLMD#################MMMDD#....",
        "...#LMD#...................#DD#.....",
        "...#LMD#...................#D#......",
        "..#LMD#....................##.......",
        "..#LM#..............................",
        "..#LM#..............................",
        "..#L#...............................",
        "..#D#...............................",
        "..###..............................."
    )

    fun pixels():IntArray {
        val px=IntArray(SIZE*SIZE)
        for((row,line) in arrow.withIndex()) for((x,c) in line.withIndex()) {
            if(c=='.')continue
            val at=(row+1)*SIZE+x
            val opposite=px.lastIndex-at
            when(c) {
                '#' -> {px[at]=0xff1b1430.toInt(); px[opposite]=px[at]}
                'D' -> {px[at]=0xff167575.toInt(); px[opposite]=0xffb55033.toInt()}
                'M' -> {px[at]=0xff54e4c1.toInt(); px[opposite]=0xffffac43.toInt()}
                'L' -> {px[at]=0xffb4ffe0.toInt(); px[opposite]=0xffffdc84.toInt()}
                'W' -> {px[at]=0xfff2fffc.toInt(); px[opposite]=0xfffffce9.toInt()}
                else -> error("Unmapped exchange ink $c")
            }
        }
        return px
    }
}
