package com.shamelessabyss.vesperwake.core

fun main() {
    val air=Tile.AIR; val stone=Tile.STONE; val lumen=Tile.LUMEN
    fun row(wall:Boolean):(Int,Int)->Tile = { x,y -> when {
        y!=0 -> stone
        x==2 -> lumen
        x==0 || x==3 || (x==1 && !wall) -> air
        else -> stone
    } }
    for (wall in listOf(true,false)) {
        val tile=row(wall)
        val reach=CaveLight.sampleTiles(0,0,5,1,0,0,emits={_,_->false},tile=tile)
        check(OreVisibility.shown(2,0,false,tile,{_,_->false}) { x,y->reach.at(x,y)>0 }==!wall)
        check(reach.at(3,0)==0)
    }
    val tile=row(true)
    val lamp=CaveLight.sampleTiles(0,0,5,1,0,0,emits={x,y->x==2&&y==0},tile=tile)
    check(lamp.at(3,0)==7)
    check(OreVisibility.shown(2,0,false,tile,{x,y->x==3&&y==0},{_,_->false}))
    check(OreVisibility.shown(2,0,true,tile,{_,_->false},{_,_->false}))
    check(!OreVisibility.shown(2,0,false,tile,{_,_->false},{x,y->x==2&&y==0}))
    check(!OreVisibility.shown(2,0,false,{x,y->if(x==3&&y==-1) air else if(x==2&&y==0) lumen else stone},
        {_,_->true},{_,_->true}))
    check(!OreVisibility.shown(Int.MAX_VALUE,0,true,{_,_->error("out of bounds")},{_,_->true},{_,_->true}))
    fun appearance(placed:Boolean,exposed:Boolean)=OreVisibility.classify(2,0,placed,tile,
        { x,y -> exposed && x==3 && y==0 },{_,_->false})
    check(appearance(placed=false,exposed=false)==OreVisibility.HIDDEN)
    check(appearance(placed=false,exposed=true)==OreVisibility.NATURAL)
    check(appearance(placed=true,exposed=false)==OreVisibility.INSTALLED)
    check(OreVisibility.classify(1,0,true,tile,{_,_->true},{_,_->true})==OreVisibility.HIDDEN)
    println("ORE_VISIBILITY_PASS: blocked natural ore is camouflaged; placed, open and newly lit faces behave distinctly")
}
