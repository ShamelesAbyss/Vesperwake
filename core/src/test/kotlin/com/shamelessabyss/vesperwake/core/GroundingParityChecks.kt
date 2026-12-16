package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import kotlin.math.floor

/** Independent old whole-body query, fed actual fixed-tick poses rather than invented coordinates. */
fun checkSwitchbackGroundingParity() {
    var samples=0
    var confirmed=0
    var airborne=0
    var straddling=0
    for(seed in -6L..6L) {
        val world=Sandbox.begin(seed)
        repeat(576) { tick ->
            val direction=if((tick/96)%2==0) 1.0 else -1.0
            val move=if(tick%48 in 3..34) direction*(.34+(tick%7)*.11) else 0.0
            world.tick(Input(jump=tick%29==0,moveAxis=move))
            val before=world.encode()
            val velocity=ByteBuffer.wrap(before).getDouble(32)
            val left=floor(world.x-.28).toInt()
            val right=floor(world.x+.279999).toInt()
            val row=floor(world.y+.72+.04).toInt()
            val probe=world.y+.04
            val upper=floor(probe-.72).toInt()
            val lower=floor(probe+.719999).toInt()
            val expected=if(velocity==0.0 && left==right && world.tile(left,row)!=Tile.AIR &&
                (upper..lower).any { world.tile(left,it)!=Tile.AIR }) {
                (left.toLong() shl 32) or (row.toLong() and 0xffffffffL)
            } else Long.MIN_VALUE
            check(world.groundedCell()==expected && world.encode().contentEquals(before))
            samples++
            if(left!=right) straddling++
            if(velocity!=0.0) airborne++
            if(expected!=Long.MIN_VALUE) confirmed++
        }
    }
    check(samples==7488 && confirmed>0 && airborne>0 && straddling>0)
    println("SWITCHBACK_GROUND_PARITY_PASS: $samples real fixed ticks; grounded=$confirmed airborne=$airborne straddling=$straddling")
}
