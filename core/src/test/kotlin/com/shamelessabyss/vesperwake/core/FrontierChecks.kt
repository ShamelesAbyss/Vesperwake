package com.shamelessabyss.vesperwake.core

fun checkCaveFrontier() {
    fun compare(x:Int,y:Int,w:Int,h:Int,px:Int,py:Int,tile:(Int,Int)->Tile) {
        val a=ReferenceCaveLight.sampleTiles(x,y,w,h,px,py,tile)
        val b=CaveLight.sampleTiles(x,y,w,h,px,py,tile)
        for(row in y until y+h) for(col in x until x+w)
            check(a.at(col,row)==b.at(col,row)) { "light parity at $col,$row" }
    }
    compare(-48,-32,96,64,0,0) { _,_->Tile.AIR }
    compare(-48,-32,96,64,0,0) { _,_->Tile.LUMEN }
    compare(-48,-32,96,64,0,0) { x,y->if(x==2) Tile.STONE else if(y==0 && x==3) Tile.LUMEN else Tile.AIR }
    repeat(128) { seed ->
        val world=Sandbox(seed.toLong())
        compare(seed%49-26, seed%23-5, 48, 28, 0, 7, world::tile)
        val random=kotlin.random.Random(seed)
        val grid=Array(32*32) { when(random.nextInt(12)){ 0->Tile.LUMEN; 1,2,3->Tile.STONE; else->Tile.AIR } }
        compare(-8,-8,16,16,1,1) { x,y->grid[(y+16)*32+x+16] }
    }
    println("Cave lighting frontier matched the reference entire field in 259 fixtures")
}
