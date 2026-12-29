// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** A species index of a single paused field report. Separate observations
 * of the same species do not imply that the same individual made them. */
internal data class FieldStudy(val kind:Int,val name:String,val evidence:List<String>,val marks:Long=0L) {
    val medium get()=when(kind) {
        in 14..17 -> "Water"
        in 4..13,20,28,34,36 -> "Air"
        else -> "Ground"
    }

    companion object {
        // GENESIS ecology.rs / wild/brood.rs. Only these foot grazers can
        // have a BRD1 family or generate an observed SYN1 feeding choice.
        private fun grazer(id:Int)=when(id) {
            18,22,24,26,30,32,38,40,42->true
            else->false
        }

        fun sightings(report:FieldReading,road:WaterRoad?):List<FieldStudy> {
            val notes=linkedMapOf<Int,MutableList<String>>()
            val marks=mutableMapOf<Int,Long>()
            fun note(kind:Int,text:String,fact:Long) {
                notes.getOrPut(kind){mutableListOf()}.add(text)
                marks[kind]=(marks[kind] ?: 0L) or fact or StudyAlbum.SEEN
            }
            // The same advertised focus the player sees on Trail. Never
            // enumerate WLF1 residents, map cells, a seed or unrevealed homes.
            if(road!=null && road.expedition && road.session>0 && road.roots?.dead==false)
                road.wild?.let { p ->
                    if(p.size!=28 || p[0]!=0x574c4431 || p[14]!=0 || p[26]==90 || p[1] !in 4..43 ||
                        p[4]!=-1 && p[4]!=1 || p[7] !in 0..239 ||
                        !NightHeading.inBounds(Math.floorDiv(p[2],16),Math.floorDiv(p[3],16)))return@let
                    val place=StudyAlbum.place(road.regionId)
                    if(p[5]==13 && p[1]==18 && p[6] in 0..8191) {
                        note(18,"Reed bank   ·   A bog heron watches the frog.",place or StudyAlbum.REEDS)
                        note(19,"Reed bank   ·   Watching a candle frog.",place or StudyAlbum.REEDS)
                    } else if(p[5] in 0..12 && p[6] in 0..1) {
                        val seen=when(p[5]) {
                            3->"Moving away"
                            4->"Resting"
                            5->"Stalking"
                            6->"Following"
                            7->if(p[6]==1)"Under cover" else "Seeking cover"
                            8->"Warning stance. Move off its line or place a lamp."
                            9->"Lunging. Step off its line."
                            10->"Withdrawing"
                            11->"Feeding on a sprig"
                            12->"Keeping its distance"
                            else->"Nearby"
                        }
                        note(p[1],"Trail   ·   $seen",place or StudyAlbum.pose(p[5],p[6]))
                    }
                }
            report.family?.let { family ->
                if(!grazer(family.kind))return@let
                val settled=family.nest!=null
                val visit=report.visit?.takeIf { settled && it.kind==family.kind }
                val status=when {
                    visit?.guidingRoot==true -> if(visit.atRoot)"Waiting by a stump" else "Leading the way to a stump"
                    visit?.visits==2 -> "Trail companion   ·   Two quiet visits"
                    visit?.visits==1 -> "One quiet visit   ·   Return for a second"
                    settled -> "Family settled   ·   Follow Nest in Map"
                    family.ready -> "Pair ready   ·   Check the nest offer below"
                    else -> "A settled pair   ·   Bring two moss to start a family"
                }
                note(family.kind,status,when {
                    visit?.guidingRoot==true -> StudyAlbum.COMPANION or StudyAlbum.STUMP
                    visit?.visits==2 -> StudyAlbum.COMPANION
                    settled -> StudyAlbum.NEST
                    else -> StudyAlbum.PAIR
                })
            }
            report.flight?.let { flight ->
                // FLT1 admits only these two flyers and validates both home IDs.
                note(if(flight.owl)28 else 20,"Flight   ·   "+flight.detail.substringBefore('\n'),StudyAlbum.FLIGHT)
            }
            report.forage?.let { choice ->
                if(grazer(choice.kind))note(choice.kind,"Last forage   ·   "+choice.trail.substringBefore('\n'),StudyAlbum.FORAGE)
            }
            return notes.map { (kind,seen) -> FieldStudy(kind,checkNotNull(localSpecies(kind)),seen,marks.getValue(kind)) }
        }
    }
}
