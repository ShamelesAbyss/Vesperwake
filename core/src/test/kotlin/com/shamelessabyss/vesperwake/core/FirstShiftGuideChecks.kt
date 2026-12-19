package com.shamelessabyss.vesperwake.core

import kotlin.math.floor

fun checkFirstShiftGuide(){
    val workshop=setOf(FirstShiftGuide.Step.PRESS_STONE,FirstShiftGuide.Step.CRAFT_MOSSBOUND_PICK)
    val pack=setOf(FirstShiftGuide.Step.SELECT_MINE,FirstShiftGuide.Step.SELECT_LUMEN)
    fun expected(step:FirstShiftGuide.Step):FirstShiftGuide.Destination = when {
        step in workshop -> FirstShiftGuide.Destination.WORKSHOP
        step in pack -> FirstShiftGuide.Destination.FIELD_PACK
        step==FirstShiftGuide.Step.COMPLETE -> FirstShiftGuide.Destination.SURVEY
        else -> FirstShiftGuide.Destination.NONE
    }
    for(step in FirstShiftGuide.Step.entries)
        check(FirstShiftGuide.Objective(step,"","").destination==expected(step))
    fun state(mode:Tile=Tile.AIR,e:Int=0,m:Int=0,s:Int=0,l:Int=0,p:Boolean=false,placed:Boolean=false)=
        FirstShiftGuide.read(BackpackCatalog.fromStock(e,m,s,l,p),mode,placed).step
    check(state()==FirstShiftGuide.Step.GATHER_EARTH)
    check(state(mode=Tile.STONE)==FirstShiftGuide.Step.SELECT_MINE)
    val needsMine=FirstShiftGuide.read(BackpackCatalog.fromStock(0,0,0,0,false),Tile.STONE,false)
    val needsLumen=FirstShiftGuide.read(BackpackCatalog.fromStock(0,0,0,1,false),Tile.AIR,false)
    for(objective in listOf(needsMine,needsLumen)) {
        check(objective.destination==FirstShiftGuide.Destination.FIELD_PACK)
        check("Equip from pack" in objective.actionHint && "tap Equip" in objective.actionHint)
    }
    check(needsMine.step==FirstShiftGuide.Step.SELECT_MINE && needsLumen.step==FirstShiftGuide.Step.SELECT_LUMEN)
    println("FIELD_GUIDE_EQUIP_PASS: Mine and Lumen name the actual Pack action and explicit confirmation")
    check(state(e=2,mode=Tile.STONE)==FirstShiftGuide.Step.PRESS_STONE)
    check(state(s=2)==FirstShiftGuide.Step.GATHER_MOSS)
    check(state(s=2,m=1)==FirstShiftGuide.Step.CRAFT_MOSSBOUND_PICK)
    check(state(p=true)==FirstShiftGuide.Step.FIND_NATURAL_LUMEN)
    check(state(p=true,mode=Tile.LUMEN)==FirstShiftGuide.Step.SELECT_MINE)
    check(state(l=1)==FirstShiftGuide.Step.SELECT_LUMEN)
    check(state(l=1,mode=Tile.LUMEN)==FirstShiftGuide.Step.PLACE_LUMEN)
    check(state(placed=true)==FirstShiftGuide.Step.COMPLETE)
    val w=Sandbox.begin(8)
    val col=floor(w.x).toInt()
    val top=(0..20).first{w.tile(col,it)==Tile.MOSS}
    check(w.tile(col,top+5)==Tile.LUMEN)
    fun dry(mode:Tile,want:FirstShiftGuide.Step){
        val prior=w.encode(); val epoch=w.terrainEpoch
        val shown=FirstShiftGuide.read(w,mode)
        check(shown.step==want && shown.destination==expected(want))
        check(prior.contentEquals(w.encode()) && epoch==w.terrainEpoch)
        check(FirstShiftGuide.read(Sandbox.decode(prior),mode)==shown)
    }
    repeat(20){w.tick()}
    fun mine(x:Int,y:Int) {
        val need=w.requiredMiningTicks(w.tile(x,y)); check(need>0)
        repeat(need){i->
            check(w.workMine(x,y)==if(i==need-1)MineResult.MINED else MineResult.WORKING)
            w.tick()
        }
        repeat(20){w.tick()}
    }
    fun mineBelow(t:Tile){
        val down=checkNotNull(ToolRay.trace(w.x,w.y,0.0,1.0,1.0,w::tile).mine)
        check(down.x==col && w.tile(down.x,down.y)==t)
        mine(down.x,down.y)
    }
    dry(Tile.AIR,FirstShiftGuide.Step.GATHER_EARTH)
    mineBelow(Tile.MOSS); repeat(4){mineBelow(Tile.EARTH)}
    dry(Tile.AIR,FirstShiftGuide.Step.PRESS_STONE)
    check(w.craft(Recipe.PRESS_STONE,2))
    dry(Tile.AIR,FirstShiftGuide.Step.CRAFT_MOSSBOUND_PICK)
    val stoneBefore=w.requiredMiningTicks(Tile.STONE)
    val lumenBefore=w.requiredMiningTicks(Tile.LUMEN)
    check(w.craftMossboundPick())
    check(w.requiredMiningTicks(Tile.STONE)<stoneBefore && w.requiredMiningTicks(Tile.LUMEN)<lumenBefore)
    dry(Tile.AIR,FirstShiftGuide.Step.FIND_NATURAL_LUMEN)
    mineBelow(Tile.LUMEN)
    dry(Tile.AIR,FirstShiftGuide.Step.SELECT_LUMEN); dry(Tile.LUMEN,FirstShiftGuide.Step.PLACE_LUMEN)
    val help=FirstShiftGuide.read(w,Tile.LUMEN).actionHint
    check(help.contains("Four corners") && help.contains("X means blocked") && help.contains("tap Use once"))
    val savedBeforeBlocked=w.encode()
    val bodyY=floor(w.y).toInt()
    check(w.placementCheck(col,bodyY,Tile.LUMEN)==PlacementStatus.BODY_OVERLAP)
    val refusal=w.placeWithResult(col,bodyY,Tile.LUMEN)
    check(refusal==PlacementResult.Rejected(PlacementStatus.BODY_OVERLAP))
    check(ChimeSynthesis.placementCue(Tile.LUMEN,refusal)==null)
    check(w.encode().contentEquals(savedBeforeBlocked) && w.count(Tile.LUMEN)==1)
    val up=checkNotNull(ToolRay.trace(w.x,w.y,0.0,-1.0,1.0,w::tile).build)
    check(w.placementCheck(up.x,up.y,Tile.LUMEN)==PlacementStatus.READY)
    fun lampLight(world:Sandbox)=CaveLightWindow(placedOnly=true)
        .sample(world,up.x-2,up.y-2,5,5).at(up.x,up.y)
    val unlit=lampLight(w)
    val committed=w.placeWithResult(up.x,up.y,Tile.LUMEN)
    check(lampLight(w)>unlit)
    check(committed===PlacementResult.Placed && w.isPlacedLumen(up.x,up.y) && w.count(Tile.LUMEN)==0)
    check(ChimeSynthesis.placementCue(Tile.LUMEN,committed,w.lumenOriginAt(up.x,up.y))==GlassCue.LAMP_SETTLE)
    dry(Tile.LUMEN,FirstShiftGuide.Step.COMPLETE)
    mine(up.x,up.y)
    dry(Tile.LUMEN,FirstShiftGuide.Step.PLACE_LUMEN)
    println("First shift: single evidence-driven step, tracked actual earned terrain/lamp lifecycle, exact reads/reloads passed")
}
