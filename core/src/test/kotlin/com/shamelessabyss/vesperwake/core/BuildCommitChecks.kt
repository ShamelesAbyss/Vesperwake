package com.shamelessabyss.vesperwake.core

fun checkBuildCommitText() {
    val materials=listOf(Tile.EARTH,Tile.MOSS,Tile.STONE,Tile.LUMEN)
    val names=listOf("Earth","Moss","Stone","Lumen")
    for((i,tile) in materials.withIndex()) {
        val done=checkNotNull(BuildCommitText.accepted(tile))
        check(done.visual=="Placed ${names[i]}" && done.spoken=="${names[i]} placed.")
        val no=BuildCommitText.refused(tile,PlacementStatus.NO_STOCK)
        check(no.visual=="No ${names[i]} carried" && no.spoken.contains("not placed"))
        val refused=(PlacementStatus.entries.map { BuildCommitText.refused(tile,it) }+
            BuildCommitText.refused(tile,null)+BuildCommitText.exhausted(tile))
        check(refused.map { it.visual }.distinct().size==9)
        check(refused.none { it==done || it.visual.startsWith("Placed ") })
        check(refused.all { it.spoken.isNotBlank() && it.visual.length<=35 })
    }
    check(BuildCommitText.accepted(Tile.AIR)==null && BuildCommitText.accepted(Tile.BEDROCK)==null)
    check(BuildCommitText.refused(Tile.AIR,PlacementStatus.NO_STOCK).visual=="Material cannot be placed")
    println("Build commit copy: four materials, nine distinct refusal reasons, bounded copy")
}
