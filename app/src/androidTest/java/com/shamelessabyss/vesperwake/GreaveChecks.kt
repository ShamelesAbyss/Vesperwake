// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.roundToInt

/** Original rear/lead knee stamp centers in the unmirrored Surveyor cells.
 * Deliberately independent of the equipment and leg registration helpers. */
internal object GreaveChecks {
    private val joints=intArrayOf(
        11,36,25,36,
        12,36,23,36,
        15,35,21,36,
        18,34,20,36,
        19,34,18,36,
        21,35,16,36,
        21,36,15,36,
        19,36,16,36,
        17,36,19,35,
        16,36,22,34,
        14,36,23,34,
        12,36,25,35,
        13,35,25,36,
        15,34,24,37,
        17,33,22,37,
        20,33,20,36,
        22,33,18,36,
        23,34,18,35,
        21,36,17,35,
        20,37,19,34,
        18,37,21,33,
        16,36,24,33,
        14,36,26,33,
        14,35,26,34,
        15,31,23,35,
        19,30,22,34,
        23,29,19,35,
        25,29,15,36,
        26,31,12,34,
        25,33,11,32,
        23,35,15,31,
        22,34,19,30,
        19,35,23,29,
        15,36,25,29,
        12,34,26,31,
        11,32,25,33
    )

    fun verify(pixels:IntArray) {
        val kit=RootsPanel(0,IntArray(256){if(it==7)100 else 0},IntArray(256),IntArray(256),worn=1 shl 8)
        val batch=LumenQuadBatch(64)
        val seen=BooleanArray(36)
        for(clip in 0..2)for(beat in 0..11)for(reduced in listOf(false,true))for(left in listOf(false,true)) {
            val dx=(if(clip==0).06 else .105)*(if(left)-1 else 1)
            val motion=HeroStride.layer(TrailPose.NORMAL,kit,true,false,dx,(beat+.5)/12.0,1.0,100L,true,false,null)
            val pose=HeroMotion.essential(Windrunner.layer(motion,kit,clip==2),reduced)
            val index=if(clip==2)24+pose.slot-299 else pose.slot-18
            check(pose.gait && index/12==clip)
            seen[index]=true
            batch.clear()
            batch.surveyor(4,16f,24f,32f,left,pose)
            kit.outfit(batch,16f,24f,32f,left,4,false,pose=pose)
            val q=batch.floats
            var count=0
            for(n in 1 until batch.count) {
                val o=n*16
                if(q[o+2]-q[o]!=5f || q[o+3]-q[o+1]!=5f)continue
                val l=q[o].roundToInt()
                val x=if(left)32-l-5 else l
                val y=q[o+1].roundToInt()
                val joint=index*4+count*2
                check(x+2==joints[joint] && y+2==joints[joint+1]) { "Plate $count missed knee on $pose" }
                var opaque=0
                for(dy in y..y+4)for(dx0 in x..x+4) {
                    check(dy in 0..47 && dx0 in 0..31)
                    val at=(TrailSheet.top(pose)+dy)*TrailSheet.WIDTH+TrailSheet.left(pose)+dx0
                    if(pixels[at] ushr 24!=0)opaque++
                }
                check(opaque>=18) { "Plate $count floats on $pose" }
                count++
            }
            check(count==2 && batch.dropped==0)
        }
        check(seen.all { it })
    }
}
