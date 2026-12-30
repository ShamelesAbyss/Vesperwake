// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.BackpackCatalog

/** One line at Ivy's counter. Her memory belongs to this world, even if
 * another Hero visits or the house moves. No offer or saved dialogue state. */
internal object IvyNotes {
    fun read(road:WaterRoad?,stores:NightStores?,quote:LanternOrders?,
             stock:BackpackCatalog.Snapshot,guide:HuntGuide):String? {
        if(road==null || stores==null || stores.session!=road.session)return null
        val stall=stores.stall ?: return null
        if((stall.boards ?: return null)<NightStores.Trader.IVY.boards)return null
        // The journal rejects unconfirmed seals and health in the gap
        // between a call and its first warning. An unbound save has no foe yet.
        if(TrailJournal.read(road,stock,stores,guide)==null)return null
        val kind=road.wild?.get(24) ?: return null
        if(kind==0)return "My mother taught me to grind moss by ear. Hear the scrape turn soft? It’s ready."
        if(BlightFlora.wax(road.wild))
            return "You smell of Wax. Crouch in gold pollen. Leap toward the wolf. It’ll swear you’re still there."
        val choir=guide.claimed(7)
        val saint=guide.claimed(8)
        val shade=quote!=null && quote.boards==stall.boards && quote.copper==stall.coins && quote.treeOffset!=0
        return when {
            kind==3 && !choir && !saint ->
                "I wrap my jars in moss when the Choir sings. Stand on moss when the Saint of Wax sends Spores."
            kind==3 && choir && !saint ->
                "My jars sit still since you beat the Choir. Stand on moss for the Saint’s Spores."
            kind==3 && saint && !choir ->
                "The Saint is quiet. My jars still shake. Call the Choir, then set Lumen beside you for Fracture."
            choir && saint && shade ->
                "The Choir and the Saint are quiet. I grind herbs under your tree now. Even Wick comes to sit."
            choir && saint -> "You silenced the Choir and the Saint. Wick can hear me singing at my mortar again."
            choir -> "You quieted the Choir. I can hear my pestle tapping out my mother’s tune again."
            saint -> "Since you beat the Saint of Wax, I’ve opened my shutters. The moss likes the rain."
            kind==1 -> "The Hollow Choir rattles my jars. Call it first, then set Lumen beside you for Fracture."
            else -> "I keep moss by the door. Stand on moss when the Saint of Wax sends Spores."
        }
    }
}
