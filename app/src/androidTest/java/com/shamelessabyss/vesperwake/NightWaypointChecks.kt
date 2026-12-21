// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.*

/** Exercise the actual map renderer and hit plane. Synthetic observations only. */
internal object NightWaypointChecks {
    fun verify() {
        val chart=NightChart()
        val marks=listOf(Trailmark(31,27,21))
        val cells=IntArray(27*17)
        val center=8*27+13
        cells[center+2]=Tile.LUMEN.ordinal
        val water=ByteArray(cells.size)
        water[center-2]=8
        fun sight(time:Long,x:Int,y:Int,sid:Long=4L,lit:Boolean=true) {
            chart.observe(sid,time,x+.4,y+.2,time,x-13,y-8,27,17,cells,water,
                if(lit) null else PrismaVisibilityMask(BooleanArray(cells.size)),
                null,null,marks,31,null,Biome.LANTERNFEN,24f,16f)
        }
        val ink=NightHits(200,120)
        check(chart.pin(0,0,0)==null && chart.pin(0,ink,1)==null)
        check(runCatching { NightHits(401,216) }.isFailure)
        check(runCatching { NightHits(400,217) }.isFailure)
        sight(20,-1,20)
        val frame=NightChart.Viewport(-1,20,.2f)
        val old=chart.pixels(200,120,frame)
        chart.pixels(200,120,frame,ink)
        check(ink.pixel(-1f,1f,600,360)==-1 && ink.pixel(Float.NaN,0f,600,360)==-1)
        check(ink.pixel(0f,0f,0,360)==-1 && ink.pixel(0f,360f,600,360)==-1)
        val shadow=ink.pixel(345f,180f,600,360)
        check(chart.cell(2,20)==0 && chart.pin(0,ink,shadow)==null && chart.pin(0,2,20)==null)
        check(chart.pin(0,ink,-1)==null && chart.pin(0,ink,ink.cells.size)==null)
        val tapped=ink.pixel(270f,180f,600,360)
        val wet=NightWaypoint(0,-3,20)
        check(chart.pin(0,ink,tapped)==wet && chart.following==wet)
        check(!chart.pixels(200,120,frame).contentEquals(old))
        check(chart.pin(1,-3,20)==wet && chart.waypoint(1)==null)
        check(chart.pin(1,1,20)==NightWaypoint(1,1,20))
        check(chart.pin(2,-1,20)==NightWaypoint(2,-1,20))
        check(chart.pin(3,-1,20)==null && chart.pin(-1,-1,20)==null)
        check(chart.pin(0,2,20)==null && chart.waypoint(0)==wet)
        chart.follow(0)
        check(chart.following==wet && chart.bearing==marks.single() && chart.flags===marks)
        check(wet.compass(-3,20)=="A HERE" && wet.compass(0,24)=="A NW 5")
        check(wet.compass(-6,16)=="A SE 5" && wet.compass(-3,19)=="A S 1")
        check(wet.directions(0,24).contains("west 3 · up 4"))
        chart.erase(1)
        chart.follow(1)
        check(chart.following==wet)
        chart.follow(null)
        check(chart.following==null && chart.bearing==marks.single())
        chart.follow(0)
        sight(40,930,20)
        check(chart.pin(1,ink,tapped)==null && chart.following==wet)
        check(wet.compass(chart.x,chart.y)=="A W 933")
        // Two distinct display shapes. The territory between the two
        // known windows must remain empty on both, even under a map icon.
        for((w,h) in listOf(400 to 216,94 to 216)) {
            val map=chart.fit(w,h)
            val plane=NightHits(w,h)
            chart.pixels(w,h,map,plane)
            check(chart.pin(1,plane,(h/2)*w+w/2)==null)
            val player=plane.cells.indexOf((930L shl 32) or 20L)
            check(player>=0 && chart.pin(1,plane,player)==NightWaypoint(1,930,20))
            chart.erase(1)
        }
        chart.follow(0)
        val batch=LumenQuadBatch(1536,320)
        val atlas=LumenUiAtlas.bake()
        chart.mini(batch,atlas,600f,52f,1f,245f,410f)
        check(batch.count in 8..80 && batch.dropped==0)
        for(i in 0 until batch.count) {
            val b=i*16
            check(batch.floats[b]>=497f && batch.floats[b+2]<=600f)
            check(batch.floats[b+1]>=52f && batch.floats[b+3]<=113f)
        }
        chart.miniEnabled=false
        batch.clear()
        chart.mini(batch,atlas,600f,52f,1f,245f,410f)
        check(batch.count==0 && chart.following==wet)
        // Retain only the user's coordinates once old terrain falls out of
        // the LRU. Neither a flag nor a trailmark can disclose a tile.
        for(i in 1..800) sight(40+i.toLong(),930+48*i,20)
        check(chart.sheetCount==NightChart.LIMIT && chart.cell(-3,20)==0)
        chart.pixels(200,120,frame,ink)
        check(chart.following==wet && chart.pin(1,ink,tapped)==null && chart.pin(1,-3,20)==null)
        chart.erase(0)
        check(chart.following==null && chart.waypoint(0)==null)
        sight(2,-3,20)
        check(chart.waypoint(2)==null)
        check(chart.pin(1,-3,20)!=null)
        chart.pixels(200,120,frame,ink)
        sight(5,-3,20,5L,false)
        check(chart.following==null && chart.waypoint(1)==null && chart.pin(0,ink,tapped)==null)
        check(chart.cell(-7,20)==0 && chart.pin(0,-7,20)==null)
        check(chart.bearing==marks.single() && cells[center+2]==Tile.LUMEN.ordinal)
        println("NIGHT_WAYPOINT_PASS known pixels, signed bearings, two viewport shapes, hidden tiles, stale input, LRU, rewind, new session and HUD budget")
    }
}
