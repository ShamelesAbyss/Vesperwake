package com.shamelessabyss.vesperwake.core

fun checkCampFootprintPreview() {
    fun surface(world:Sandbox,x:Int)=(1..18).first{world.tile(x,it)==Tile.MOSS}
    val seed=(0L..1024L).first { val world=Sandbox(it)
        (-3..3).all{surface(world,it)==surface(world,0)} }
    val world=Sandbox.begin(seed)
    repeat(40){world.tick()}
    val siteY=surface(world,0)-1
    fun mine(world:Sandbox,x:Int,y:Int) {
        val need=world.requiredMiningTicks(world.tile(x,y))
        check(need>0)
        repeat(need){i ->
            check(world.workMine(x,y)==if(i==need-1) MineResult.MINED else MineResult.WORKING)
            world.tick()
        }
    }
    mine(world,-2,siteY+1); mine(world,-2,siteY+2); mine(world,-2,siteY+3)
    check(world.craft(Recipe.PRESS_STONE) && world.count(Tile.MOSS)==1 && world.count(Tile.STONE)==1)
    val generation=7L
    val strength=.65
    fun aim(world:Sandbox,x:Int,y:Int)=MobileIntent(aimX=x+.5-world.x,aimY=y+.5-world.y,aimActive=true)
    fun previewAt(world:Sandbox,x:Int,y:Int,findReach:Boolean=false):Pair<MobileIntent,CampFootprintPreview.View> {
        // Find a real ray to the requested anchor, not an injected target cell.
        val strengths=if(findReach) (0..100).map{it*.01} else listOf(strength)
        for(reach in strengths) for(v in (-60..60)) {
            val input=aim(world,x,y).let { it.copy(aimY=it.aimY+v*.025) }
            val candidate=CampFootprintPreview.read(world,input,reach,generation)
            if(candidate?.left==ToolRay.Cell(x,y)) return input to candidate
        }
        error("No visible ray to $x,$y")
    }
    val saved=world.encode()
    val (input,ready)=previewAt(world,1,siteY)
    check(ready.status==CampBuildStatus.READY && ready.right==ToolRay.Cell(2,siteY))
    check(ready.matches(world.clockTicks,world.terrainEpoch,world.x,world.y,input,strength,generation))
    check(!ready.matches(world.clockTicks+1,world.terrainEpoch,world.x,world.y,input,strength,generation))
    check(!ready.matches(world.clockTicks,world.terrainEpoch+1,world.x,world.y,input,strength,generation))
    check(!ready.matches(world.clockTicks,world.terrainEpoch,world.x+.01,world.y,input,strength,generation))
    check(!ready.matches(world.clockTicks,world.terrainEpoch,world.x,world.y,input.copy(aimActive=false),strength,generation))
    check(!ready.matches(world.clockTicks,world.terrainEpoch,world.x,world.y,input.copy(aimY=input.aimY+.01),strength,generation))
    check(!ready.matches(world.clockTicks,world.terrainEpoch,world.x,world.y,input,.9,generation))
    check(!ready.matches(world.clockTicks,world.terrainEpoch,world.x,world.y,input,strength,generation+1))
    check(CampFootprintPreview.read(world,input,Double.NaN,generation)==null)
    check(CampFootprintPreview.read(world,input,strength,-1)==null)
    check(world.encode().contentEquals(saved))
    for(col in listOf(1,2)) {
        val branch=Sandbox.decode(saved)
        mine(branch,col,siteY+1)
        val edited=branch.encode()
        check(previewAt(branch,1,siteY,findReach=true).second.status==CampBuildStatus.UNSUPPORTED)
        check(branch.encode().contentEquals(edited))
    }
    val occupied=Sandbox.decode(saved)
    // Earn spare Moss so the real placement doesn't make the Camp fail on inventory first.
    mine(occupied,-3,siteY+1)
    check(occupied.place(2,siteY,Tile.MOSS))
    val edited=occupied.encode()
    check(previewAt(occupied,1,siteY).second.status==CampBuildStatus.OCCUPIED)
    check(occupied.encode().contentEquals(edited))
    check(world.buildCamp(ready.left.x,ready.left.y) && world.isCamp(ready.left.x,ready.left.y))
    println("CAMP_FOOTPRINT_PASS: genuine ray and earned stock, ready/right-occupied/both sides unsupported, stale scope, byte-neutral preview")
}
