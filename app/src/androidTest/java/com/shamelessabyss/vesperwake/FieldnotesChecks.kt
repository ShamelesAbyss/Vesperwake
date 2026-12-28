// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object FieldnotesChecks {
    fun verify(kit:IntArray) {
        val before=kit.copyOf()
        val expected=mapOf(1 to "Slipwake",2 to "Backdraw",5 to "Stormglass",6 to "Parry",13 to "Silkcut",
            14 to "Crosscut",15 to "Snare",16 to "Heelstrike",23 to "Frost and Return",
            26 to "Twin shot",27 to "Recurve",28 to "Needle")
        val seen=HashSet<TrailPose>()
        val captions=HashSet<String>()
        val rows=kitListings(kit,"",0).associateBy { it.id }
        for(id in -1..29) {
            val lesson=Fieldnotes.forItem(id)
            check(lesson?.name==expected[id])
            if(lesson==null)continue
            check(lesson.steps.size==3 && lesson.frames.size==3)
            for(pose in lesson.frames)check(pose!=TrailPose.NORMAL && seen.add(pose))
            for(line in lesson.steps)check(line.isNotBlank() && captions.add(line))
            val item=rows.getValue(id)
            check(kitListings(kit,lesson.name.lowercase(),0).contains(item))
        }
        check(seen.size==36 && captions.size==36)
        check(kitListings(kit,"Iron Stormglass",0).single().id==5)
        check(kitListings(kit,"sNaRe",4).single().id==15)
        check(kitListings(kit,"Snare",5).isEmpty())
        check(kitListings(kit,"Heelstrike Snare",0).isEmpty())
        check(kit.contentEquals(before))
    }
}
