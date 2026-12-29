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
        val second=mapOf(1 to "Shorthaft",2 to "Sunshot",13 to "Crowncut",14 to "Reprise",15 to "Wingover",16 to "Bellvault",26 to "Rainpin",28 to "Hushbell")
        val names=mutableSetOf<String>()
        for(id in -1..29) {
            val lessons=Fieldnotes.lessons(id)
            check(lessons.map { it.name }==listOfNotNull(expected[id],second[id],if(id==2)"Skirl" else null))
            for(page in lessons) {
                check(page.frames.toSet().size==3 && page.steps.size==3 && names.add(page.name))
                check(page.steps.all { it.isNotBlank() })
                check(Fieldnotes.matches(id,page.name.lowercase()))
                check(kitListings(kit,page.name.lowercase(),0).single().id==id)
            }
            check(lessons.map { it.frames }.toSet().size==lessons.size)
            for(extra in lessons.drop(1)) {
                check(extra.steps.all { captions.add(it) })
            }
        }
        check(names.size==21 && captions.size==63)
        check(kitListings(kit,"Rainpin",0).single().id==26)
        check(kitListings(kit,"Hushbell",0).single().id==28)
        check(kitListings(kit,"Yew Skirl",0).single().id==2)
        check(kitListings(kit,"Wire Crowncut",0).single().id==13)
        check(kitListings(kit,"Maul Bellvault",0).single().id==16)
        check(kitListings(kit,"Yew Shorthaft",0).isEmpty())
        check(kit.contentEquals(before))
    }
}
