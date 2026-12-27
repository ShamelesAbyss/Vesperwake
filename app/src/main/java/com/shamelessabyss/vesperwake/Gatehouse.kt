// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Cross-reference of a GAT1 room with a matching FIR1 site. The site,
 * condition and price are Rust facts, never inferred from the artwork. */
internal class Gatehouse(val watch:Int,val floor:Int,val hand:Int,val kind:Int,
    val stage:Int,val fitted:Int,val faults:Int,val service:Int,val hearthward:Boolean=false) {
    val center get()=watch+3*hand
    val title get()=when(kind){0->"Masons’ gate";1->"Tidemender’s loft";else->"Fletcher’s eyrie"}
    val side get()=if(hand<0)"west" else "east"
    val hint get()=when(service) {
        1 -> when {
            faults and 8!=0 -> "Clear the arch and restore its floor"
            faults and 1!=0 -> "Repair the $side footing"
            faults and 2!=0 -> "Clear two dry rows on the $side"
            faults and 4!=0 -> "Clear the $side roof"
            else -> "Build → Plans   /   Repair the $side room"
        }
        2 -> "Enter the $side room   /   Keeper’s rates"
        3 -> if(hearthward)"Home   /   Rest to 80 life" else "Keeper on duty   /   Pack → Kiln"
        4 -> "Keeper waiting   /   Return on foot in safety"
        else -> null
    }

    /** Coordinates always refer to the reserved bays. Never clamp them
     * or demolish a competing construction to make this design fit. */
    fun parts(desk:BuildWindow):BuildPattern? {
        if(service!=1 || faults!=0 || desk.index(center-1,floor-3)<0 ||
            desk.index(center+1,floor)<0)return null
        val cells=IntArray(9)
        for(bit in 0..8) {
            val row=2-bit/3
            val col=bit%3
            val i=desk.index(center-1+col,floor-3+row)
            val op=if(row==0)3 else 6
            if(fitted and (1 shl bit)!=0) {
                if(desk.existing(i,op)!=op)return null
                continue
            }
            if(desk.existing(i,3)!=0 || desk.existing(i,op)!=0)return null
            when(desk.status(i,op)){0,2,3->Unit;else->return null}
            cells[3*row+col]=op
        }
        return BuildPattern.capture(title,3,3) { x,y -> cells[y*3+x] }
    }

    companion object {
        const val PAGE=122
        fun read(page:IntArray,sites:List<Wayfire>):List<Gatehouse> {
            if(page.size!=28 || page[0]!=0x47415431 || page[1] !in 1..3)return emptyList()
            val homes=page[26]
            if(homes !in 0 until (1 shl page[1]) || homes.countOneBits()>1)return emptyList()
            val result=ArrayList<Gatehouse>(page[1])
            for(i in 0 until page[1]) {
                val n=2+8*i
                val room=Gatehouse(page[n],page[n+1],page[n+2],page[n+3],
                    page[n+4],page[n+5],page[n+6],page[n+7],homes and (1 shl i)!=0)
                // A blocked or dug-out watch disappears from FIR1. Keep only
                // the repair advice in this case, never a service or a waypoint.
                val damaged=room.faults and 8!=0
                val linked=sites.firstOrNull { it.x==room.watch }
                if(room.watch !in -65536..65535 || room.floor !in -4095..4096 ||
                    room.kind !in 0..2 || room.stage !in 0..2 ||
                    room.hand!=1 && room.hand!=-1 || room.fitted !in 0..511 ||
                    room.faults !in 0..15 || room.service !in 0..4 ||
                    room.hearthward && room.service<2 ||
                    (room.service>0)!=(room.stage==2) ||
                    (room.service>=2)!=(room.stage==2 && room.fitted==511 && room.faults==0) ||
                    room.center !in -65535..65534 || result.any { it.watch==room.watch } ||
                    room.service>=3 && result.any { it.service>=3 } ||
                    if(damaged)linked!=null else linked==null || linked.floor!=room.floor ||
                        linked.kind!=room.kind || linked.stage!=room.stage)return emptyList()
                result.add(room)
            }
            return result
        }
    }
}
