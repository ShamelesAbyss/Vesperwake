// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

fun main() {
    val source=EidolithLiveSceneSource()
    val q=EidolithLiveSceneSource.Request(1,2,3,4,48,32,4)
    val later=EidolithLiveSceneSource.Request(2,2,4,4,48,32,4)
    val cells=IntArray(16*8) { Tile.STONE.ordinal }
    val ore=ByteArray(cells.size)
    val mask=PrismaVisibilityMask(BooleanArray(cells.size))
    fun publish(viewport:Long,aim:Int?=6,aimY:Int?=5) =
        source.publish(viewport,0,0,16,8,cells,ore,mask,8.0,5.0,8.0,5.0,aim,aimY,2,3)
    check(source.bind(q));publish(3)
    val first=checkNotNull(source.take(q))
    check(first.key==EidolithSceneTuple.Key(1,2,3,1,4,48,32))
    check(EidolithSceneTuple.matches(first.packet,first.key)&&source.take(q)==null)
    publish(3);publish(3)
    check(checkNotNull(source.take(q)).key.frameRevision==3L)
    publish(3);publish(3,6,null)
    check(source.take(q)==null) // No stale packet when a newer actual snapshot is invalid.
    publish(3)
    check(source.bind(later)&&source.take(q)==null&&source.take(later)==null)
    publish(3);check(source.take(later)==null)
    publish(4,null,null)
    val after=checkNotNull(source.take(later))
    check(after.key.surfaceGeneration==2L&&after.key.viewportRevision==4L&&EidolithSceneTuple.matches(after.packet,after.key))
    check(source.bind(null));publish(4);check(source.take(later)==null)
    println("EIDOLITH_LIVE_SCENE_SOURCE_PASS")
}
