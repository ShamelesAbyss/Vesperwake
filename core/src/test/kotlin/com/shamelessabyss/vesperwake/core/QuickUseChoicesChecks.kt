package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

fun checkQuickUseChoices() {
    val order=listOf(Tile.AIR,Tile.EARTH,Tile.MOSS,Tile.STONE,Tile.LUMEN)
    var comparisons=0
    for(mask in 0..15) {
        val stock=IntArray(4){i->if(mask and (1 shl i)!=0) Sandbox.MAX_EDITS else 0}
        for(current in Tile.entries) {
            val choices=QuickUseChoices.options(current,stock[0],stock[1],stock[2],stock[3])
            check(choices.map{it.tile}==order && choices.map{it.count}==listOf(null,stock[0],stock[1],stock[2],stock[3]))
            check(choices.count{it.selected}==if(current==Tile.BEDROCK)0 else 1)
            for((i,item) in choices.withIndex()) {
                check(item.selected==(item.tile==current))
                check(item.available==(i==0 || stock[i-1]>0))
                comparisons++
            }
        }
    }
    check(comparisons==480)
    check(runCatching{QuickUseChoices.options(Tile.AIR,-1,0,0,0)}.exceptionOrNull() is IllegalArgumentException)
    check(runCatching{QuickUseChoices.options(Tile.AIR,0,0,0,Sandbox.MAX_EDITS+1)}.exceptionOrNull() is IllegalArgumentException)
    val world=Sandbox.begin(8)
    repeat(20){world.tick()}
    val x=floor(world.x).toInt()
    val y=(0..20).first{world.tile(x,it)==Tile.MOSS}
    check(!world.ownsMossboundPick && world.workMine(x,y)==MineResult.MINED)
    val mode=Tile.MOSS
    fun snapshot()=QuickUseChoices.options(mode,world.count(Tile.EARTH),world.count(Tile.MOSS),world.count(Tile.STONE),world.count(Tile.LUMEN))
    val seen=world.encode()
    val earned=snapshot()
    check(earned[2].selected && earned[2].available && world.encode().contentEquals(seen))
    val targetX=x+2
    val targetY=floor(world.y).toInt()-2
    check(world.tile(targetX,targetY)==Tile.AIR && world.place(targetX,targetY,mode))
    val afterPlace=world.encode()
    val depleted=snapshot()
    check(depleted[2].selected && depleted[2].count==0 && !depleted[2].available)
    check(depleted[0].available && depleted[0].count==null && !depleted[0].selected)
    check(earned[2].available && world.encode().contentEquals(afterPlace))
    println("Quick use: $comparisons stock projections and real Moss depletion; Mine stays available and inspection leaves save bytes unchanged")
}
