// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.util.Collections

/** Plans use the same capture and comparison path as player designs. Dots
 * double as alignment space when lining up adjacent spans and roof sections. */
internal fun buildPatternGallery():List<BuildPattern> {
    fun plan(name:String,vararg rows:String):BuildPattern {
        val width=rows.first().length
        require(rows.all { it.length==width })
        return checkNotNull(BuildPattern.capture(name,width,rows.size) { x,y ->
            when(rows[y][x]) {
                '.' -> 0
                'm' -> 1
                'e' -> 2
                's' -> 3
                'l' -> 4
                'w' -> 6
                'p' -> BuildPattern.PLATFORM
                'L' -> 256+4
                else -> error("Unknown plan tile")
            }
        })
    }
    return Collections.unmodifiableList(listOf(
        plan("Wayfire lamp",
            "L",
            "w",
            "s"),
        plan("Creek crossing",
            "ppp"),
        plan("Sparrow stair",
            "....pp",
            "..pp..",
            "pp...."),
        plan("Lantern bridge",
            "L.....L",
            "w.....w",
            "sppppps"),
        plan("Garden stair",
            "...m",
            "..me",
            ".mee",
            "meee"),
        plan("Lanternfen pier",
            "w...w",
            "sssss",
            ".w.w.",
            ".w.w."),
        // Center the open bays over three dry, level ground tiles. These
        // are exactly the six backing panels and three roof cells in Camp.
        plan("Trail cabin",
            "eee",
            "www",
            "www"),
        plan("Moonfir gable",
            "...m...",
            "..mem..",
            ".melem.",
            "me...em"),
        plan("Switchback",
            "....ss",
            "...s..",
            "..s...",
            ".s....",
            "s....."),
        plan("Rillstone bridge",
            ".w.....w.",
            "sssssssss",
            "sss...sss",
            ".s.....s.",
            ".s.....s."),
        plan("Mossbank lodge",
            "...m...",
            "..mem..",
            ".meeem.",
            "meeeeem",
            ".wwwww.",
            ".wwwww.",
            ".sssss."),
        plan("Hollow vault",
            "..sss..",
            ".swwws.",
            "swwwwws",
            "swwwww.",
            "swwwww.",
            "sssssss"),
        plan("Frostwatch tower",
            "s.s.s.s",
            "sssssss",
            ".swwws.",
            ".swwws.",
            ".ssssl.",
            ".swww..",
            ".swww..",
            "sssssss"),
        plan("Vitrial beacon",
            "...l...",
            "..lll..",
            ".s.L.s.",
            ".sswss.",
            "...w...",
            "..sws..",
            ".sssss."),
        plan("Cloudpine gallery",
            "..m.....m..",
            ".mem...mem.",
            "eeeeeeeeeee",
            ".www...www.",
            ".www...www.",
            "sssssssssss",
            ".www.w.www.",
            ".www.w.www.",
            "sssssssssss")
    ))
}
