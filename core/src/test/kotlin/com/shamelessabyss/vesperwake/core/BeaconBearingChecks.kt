package com.shamelessabyss.vesperwake.core

import kotlin.math.floor
fun checkBeaconBearing() {
    var tested=0
    check(BeaconBearing.around(0,0){_,_->tested++;false}==null && tested==313)
    check(BeaconBearing.around(Int.MAX_VALUE,0){_,_->error("invalid origin cannot query")}==null)
    check(BeaconBearing.around(999_999,127){x,y->
        check(x in -999_999..999_999 && y in -96..127)
        false
    }==null)
    check(BeaconBearing.around(0,0){x,y->y==0 && (x==-2 || x==2)}==
        BeaconBearing.Hint(BeaconBearing.Across.LEFT,BeaconBearing.Depth.SAME_LEVEL,BeaconBearing.Range.NEAR))
    check(BeaconBearing.around(0,0){x,y->x==8&&y==-4}==
        BeaconBearing.Hint(BeaconBearing.Across.RIGHT,BeaconBearing.Depth.ABOVE,BeaconBearing.Range.OUTER))
    val s=Sandbox.begin(8); val col=floor(s.x).toInt(); check(col==0)
    val top=(0..20).first{s.tile(col,it)==Tile.MOSS}
    check(s.tile(col,top+5)==Tile.LUMEN && BeaconBearing.sample(s)==null)
    repeat(20){s.tick()}
    fun mine(x:Int,y:Int){
        val needed=s.requiredMiningTicks(s.tile(x,y)); check(needed>0)
        repeat(needed){i->
            check(s.workMine(x,y)==if(i+1==needed) MineResult.MINED else MineResult.WORKING)
            s.tick()
        }
    }
    for(row in top..top+5){
        val down=checkNotNull(ToolRay.trace(s.x,s.y,0.0,1.0,1.0,s::tile).mine)
        check(down.x==col && down.y==row)
        mine(down.x,down.y); repeat(20){s.tick()}
    }
    check(s.count(Tile.LUMEN)==1 && BeaconBearing.sample(s)==null)
    s.tick(Input(jump=true)); var restored=false
    repeat(18){
        if(!restored && s.y+.72<=top+5 && s.place(col,top+5,Tile.LUMEN)) restored=true
        s.tick()
    }
    check(restored && s.tile(col,top+5)==Tile.LUMEN && !s.isPlacedLumen(col,top+5) && BeaconBearing.sample(s)==null)
    fun appearance(world:Sandbox,x:Int,y:Int):Byte =
        OreVisibility.appearance(world,CaveLight.sample(world,x-1,y-1,3,3),x,y)
    check(appearance(s,col,top+5)==OreVisibility.NATURAL)
    repeat(20){s.tick()}
    mine(col,top+5); repeat(20){s.tick()}
    val up=checkNotNull(ToolRay.trace(s.x,s.y,0.0,-1.0,1.0,s::tile).build)
    check(s.place(up.x,up.y,Tile.LUMEN) && s.isPlacedLumen(up.x,up.y))
    val raw=s.encode(); val live=checkNotNull(BeaconBearing.sample(s))
    check(live.across==BeaconBearing.Across.SAME_COLUMN && live.depth==BeaconBearing.Depth.ABOVE)
    val reopened=Sandbox.decode(raw)
    check(BeaconBearing.sample(reopened)==live && s.encode().contentEquals(raw))
    check(appearance(s,up.x,up.y)==OreVisibility.INSTALLED)
    check(appearance(reopened,up.x,up.y)==OreVisibility.INSTALLED)
    mine(up.x,up.y); check(BeaconBearing.sample(s)==null)
    check(appearance(s,up.x,up.y)==OreVisibility.HIDDEN)
    println("Beacon bearing: 313-query bound, natural restoration excluded, earned placement/reload/removal passed")
}
