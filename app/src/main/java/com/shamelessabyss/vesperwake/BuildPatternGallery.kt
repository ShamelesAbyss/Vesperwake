// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.util.Collections

/** Plans use the same capture and comparison path as player designs. Dots
 * double as alignment space when lining up adjacent spans and roof sections. */
internal fun buildPatternGallery():List<BuildPattern> {
    return Collections.unmodifiableList(listOf(
        planRows("Wayfire lamp",
            "L",
            "w",
            "s"),
        planRows("Creek crossing",
            "ppp"),
        planRows("Sparrow stair",
            "....pp",
            "..pp..",
            "pp...."),
        planRows("Lantern bridge",
            "L.....L",
            "w.....w",
            "sppppps"),
        planRows("Garden stair",
            "...m",
            "..me",
            ".mee",
            "meee"),
        planRows("Lanternfen pier",
            "w...w",
            "sssss",
            ".w.w.",
            ".w.w."),
        // Center the open bays over three dry, level ground tiles. These
        // are exactly the six backing panels and three roof cells in Camp.
        planRows("Trail cabin",
            "eee",
            "www",
            "www"),
        planRows("Moonfir gable",
            "...m...",
            "..mem..",
            ".melem.",
            "me...em"),
        planRows("Switchback",
            "....ss",
            "...s..",
            "..s...",
            ".s....",
            "s....."),
        planRows("Rillstone bridge",
            ".w.....w.",
            "sssssssss",
            "sss...sss",
            ".s.....s.",
            ".s.....s."),
        planRows("Mossbank lodge",
            "...m...",
            "..mem..",
            ".meeem.",
            "meeeeem",
            ".wwwww.",
            ".wwwww.",
            ".sssss."),
        planRows("Hollow vault",
            "..sss..",
            ".swwws.",
            "swwwwws",
            "swwwww.",
            "swwwww.",
            "sssssss"),
        planRows("Frostwatch tower",
            "s.s.s.s",
            "sssssss",
            ".swwws.",
            ".swwws.",
            ".ssssl.",
            ".swww..",
            ".swww..",
            "sssssss"),
        planRows("Vitrial beacon",
            "...l...",
            "..lll..",
            ".s.L.s.",
            ".sswss.",
            "...w...",
            "..sws..",
            ".sssss."),
        planRows("Cloudpine gallery",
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

internal fun planRows(name:String,vararg rows:String):BuildPattern {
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
