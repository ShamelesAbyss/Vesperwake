package com.shamelessabyss.vesperwake.core

fun checkToolRay() {
    fun cell(x:Int,y:Int)=ToolRay.Cell(x,y)
    fun trace(dx:Double,dy:Double,strength:Double=.0,tile:(Int,Int)->Tile)=ToolRay.trace(.5,.5,dx,dy,strength,tile)
    val air:(Int,Int)->Tile={_,_->Tile.AIR}
    check(trace(1.0,0.0,.0,air).build==cell(2,0))
    check(trace(1.0,0.0,1.0,air).build==cell(4,0))
    check(trace(-1.0,-0.0,1.0,air).build==cell(-4,0))
    check(trace(0.0,-1.0,1.0,air).build==cell(0,-4))
    check(trace(.0,.0,1.0,air)==ToolRay.Targets())
    check(trace(Double.NaN,.0,1.0,air)==ToolRay.Targets())
    check(trace(1.0,0.0,Double.POSITIVE_INFINITY,air)==ToolRay.Targets())
    check(ToolRay.trace(Int.MAX_VALUE.toDouble(),0.0,1.0,0.0,1.0,air)==ToolRay.Targets())
    check(trace(1.0,0.0,1.0){x,y->if(y==0 && x in 2..3) Tile.EARTH else Tile.AIR}==ToolRay.Targets(cell(2,0),cell(1,0)))
    check(trace(1.0,0.0,1.0){x,y->if(x==2 && y==0) Tile.BEDROCK else Tile.AIR}==ToolRay.Targets(null,cell(1,0)))
    check(trace(1.0,1.0,1.0){x,y->if(x==1 && y==0 || x==0 && y==1 || x==2 && y==2) Tile.STONE else Tile.AIR}==ToolRay.Targets(cell(1,0),null))
    check(trace(1.0,1.0,1.0){x,y->if(x==0 && y==1 || x==2 && y==2) Tile.STONE else Tile.AIR}==ToolRay.Targets(cell(0,1),null))
    check(trace(1.0,1.0,1.0){x,y->if(x==2 && y==2) Tile.STONE else Tile.AIR}==ToolRay.Targets(cell(2,2),cell(1,1)))
    check(trace(1.0,1.0,1.0){x,y->if(x==0 && y==0) Tile.STONE else Tile.AIR}==ToolRay.Targets())
    for(seed in 0L..63L) {
        val w=Sandbox(seed); val copy=Sandbox.decode(w.encode())
        for(dir in -3..3) {
            val r=ToolRay.trace(w.x,w.y,dir.toDouble(),1.0,.6,w::tile)
            check(r==ToolRay.trace(copy.x,copy.y,dir.toDouble(),1.0,.6,copy::tile))
            r.mine?.let { check(w.tile(it.x,it.y)!=Tile.AIR && w.tile(it.x,it.y)!=Tile.BEDROCK) }
            r.build?.let { check(w.tile(it.x,it.y)==Tile.AIR) }
        }
    }
    println("Tool ray: nearest blockers, safe corner traversal and 448 replayed world directions passed")
}
