// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** The journal and the displayed chart can be a frame apart. A destination
 * is valid only while both still disclose the same WAY1 object. */
internal fun NightChart.followJournal(session:Long,live:WaterRoad?,place:NightHeading):Boolean {
    if(session<=0L || live==null || live.session!=session || !live.expedition || live.duel ||
        place.code !in '1'..'9' || !NightHeading.inBounds(place.x,place.y))return false
    val slot=place.code-'1'
    fun disclosed(page:SiteSurvey?)=page!=null && page.mask in 1..511 &&
        page.mask and (1 shl slot)!=0 && page.places.singleOrNull { it.code==place.code }===place
    if(!disclosed(live.sites) || !disclosed(notes) ||
        live.landmarks.any { it.slot==slot && !it.known })return false
    return guideToSite(place)
}

/** Frame the two known endpoints only. Keep fog intact between them and
 * leave the same marker margin as the full overview on a cover display. */
internal fun NightChart.journalFrame(place:NightHeading,width:Int,height:Int):NightChart.Viewport {
    val step=maxOf(.2f,(abs(place.x-x)+1f)/(width.coerceAtLeast(21)-20),
        (abs(place.y-y)+1f)/(height.coerceAtLeast(21)-20))
    return NightChart.Viewport(Math.floorDiv(x+place.x,2),Math.floorDiv(y+place.y,2),step)
}
