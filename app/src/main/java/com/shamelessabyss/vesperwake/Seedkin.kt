// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Read-only observations from one paused world. Only a current, complete
 * offer can cross back into the world lane. Rust validates it again there. */
internal class FieldFamily private constructor(
    val heading:String, val message:String, val revision:Int, val ready:Boolean
) {
    companion object {
        const val PAGE=106
        const val OFFER=273
        private fun pace(drive:Int)=when(drive) {
            1,2->"cautious"
            3->"measured"
            else->"bold"
        }
        fun read(p:IntArray):FieldFamily? {
            if(p.size!=28 || p[0]!=0x42524431 || p[1]<0 || p[2] !in 1..6 ||
                p[3]!=(if(p[2]==4) OFFER else 0) || p[4]<0 || p[5]!=2 ||
                p[18]<0 || (19..27).any { p[it]!=0 })return null
            val stage=p[2]
            val name=localSpecies(p[6])
            if(stage>=3 && (name==null || p[7] !in 1..5 || p[8] !in 1..5 ||
                (p[12]==p[14] && p[13]==p[15])))return null
            if((stage==4 && p[4]<2) || (stage==3 && p[4]>=2) ||
                (stage>=5 && p[9] !in 1..5))return null
            val parents="Parents   ·   "+pace(p[7])+" and "+pace(p[8])
            val message=when(stage) {
                1->"Look for two grazing animals of one kind. Give them a stretch of dry ground and room to settle."
                2->"Stay close to the pair. Wait for them to settle together away from danger."
                3->"$parents\nGather two moss to make a nest. You have ${p[4]}."
                4->"$parents\nLeave moss for this pair to raise a young one. Only one family can settle in this world."
                else->"$parents\nYoung   ·   "+pace(p[9])+"   ·   Home at ${p[10]}\n"+
                    if(stage==5)"The family is nearby." else "Return to the nesting ground. Keep the path dry and open."
            }
            return FieldFamily(name?.let { "$it   ·   Family" } ?: "Nesting ground",message,p[1],stage==4)
        }
    }
}

internal class PlantingWindow private constructor(val heading:String,val message:String) {
    companion object {
        const val PAGE=107
        fun read(p:IntArray):PlantingWindow? {
            if(p.size!=28 || p[0]!=0x49524731 || p[1] !in 0..2 || p[4] !in 1..20 ||
                p[5]<=0 || p[6]<=0 || (7..27).any { p[it]!=0 })return null
            val full=p[5].toLong()
            val due=when(p[1]){1->full*3/4;2->full/2;else->full}
            if(due!=p[6].toLong())return null
            val name=RootsPanel.species.getOrNull(p[4]) ?: return null
            fun seconds(n:Long)=(n+59)/60
            val note=when(p[1]) {
                1->"Fresh soil   ·   The ground is in growth."
                2->"Irrigated soil   ·   Keep the waterwheel running."
                else->"Ordinary soil   ·   Try planting below a working waterwheel."
            }
            return PlantingWindow("$name   ·   Grove", "$note\nPlant now at ${p[2]}   ·   ${seconds(due)} s to maturity"+
                if(due==full)"" else "\nUsual growth time   ·   ${seconds(full)} s")
        }
    }
}
