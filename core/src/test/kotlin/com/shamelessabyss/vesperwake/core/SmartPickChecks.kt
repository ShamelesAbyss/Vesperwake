// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import com.shamelessabyss.vesperwake.core.ToolRay.MiningPath
import kotlin.math.hypot

/** Run through the ordinary pad reducer. An observed candidate never authorizes
 * a hit and an empty line must not pull the pick into a neighbouring wall. */
internal fun checkSmartPick() {
    var samples=0
    val stone={ x:Int,y:Int -> if(x==2 && y in 0..1) Tile.STONE else Tile.AIR }
    for((width,height) in listOf(320 to 520,640 to 320,1080 to 2424,2076 to 2152,2152 to 2076)){
        for(mirror in listOf(false,true)) {
            val pad=MobileInput()
            val w=width.toDouble()
            val h=height.toDouble()
            val radius=minOf(w,h)/20
            val start=if(mirror)w*.2 else w*.8
            pad.configure(w,h,radius,mirrored=mirror)
            pad.armMining(true,automatic=false)
            check(pad.down(1,start,h*.8))
            for(drift in listOf(-.10,-.001,0.0,.001,.10)) {
                check(pad.move(1,start+.9*radius,h*.8+drift*radius))
                val aim=pad.snapshot()
                check(aim.aimActive && !aim.mineRequested)
                val pose=checkNotNull(aim.aimStick)
                val strength=hypot(pose.dx,pose.dy)/pose.radius
                fun pick(path:MiningPath)=ToolRay.smartMine(.5,1.0,aim.aimX,aim.aimY,strength,path,stone)
                check(pick(MiningPath.WALK)==ToolRay.Cell(2,0))
                check(pick(MiningPath.SINGLE)==ToolRay.Cell(2,1))
                check(pick(MiningPath.FREE)==ToolRay.trace(.5,1.0,aim.aimX,aim.aimY,strength,stone).mine)
                check(!pad.snapshot().mineRequested)
                for(direction in listOf(-1,1)){
                    check(pad.move(1,start+drift*radius,h*.8+direction*.9*radius))
                    val axis=pad.snapshot()
                    val shaft={ x:Int,y:Int -> if(x != -1 || y==direction*3) Tile.EARTH else Tile.AIR }
                    for(path in listOf(MiningPath.SINGLE,MiningPath.WALK)){
                        for(edge in listOf(-.99,-.01)){
                            check(ToolRay.smartMine(edge,.5,axis.aimX,axis.aimY,1.0,path,shaft)==ToolRay.Cell(-1,direction*3))
                            check(ToolRay.smartMine(edge,.5,axis.aimX,axis.aimY,0.0,path,shaft)==null)
                            check(ToolRay.smartMine(edge,.5,axis.aimX,axis.aimY,1.0,path){ x,_ ->
                                if(x == -1)Tile.AIR else Tile.STONE
                            }==null)
                            samples++
                        }
                    }
                }
            }
            check(pad.up(1) && !pad.snapshot().mineRequested && !pad.snapshot().aimActive)
        }
    }

    // Only the leading face is eligible. Do not dig past an impassable
    // column, through a floor, or into a neighbouring tile on manual aim.
    // A wall exactly at minimum horizontal reach still needs a little
    // more stick travel to put an angled head-height bearing on its face.
    check(ToolRay.smartMine(.5,1.0,1.0,0.0,0.0,MiningPath.WALK,stone)==null)
    check(ToolRay.smartMine(.5,1.0,1.0,0.0,.1,MiningPath.WALK,stone)==ToolRay.Cell(2,0))
    val bedrock={ x:Int,y:Int -> if(x==1 && y==0) Tile.BEDROCK else stone(x,y) }
    check(ToolRay.smartMine(.5,1.0,1.0,.001,1.0,MiningPath.WALK,bedrock)==null)
    check(ToolRay.smartMine(.5,1.0,1.0,.001,1.0,MiningPath.SINGLE,bedrock)==ToolRay.Cell(2,1))
    check(ToolRay.exact(.5,1.0,WorldPoint(2.2,.4),true,bedrock)==null)
    check(ToolRay.exact(.5,1.0,WorldPoint(2.2,1.4),true,bedrock)==ToolRay.Cell(2,1))
    check(ToolRay.smartMine(.5,1.71,1.0,0.0,1.0,MiningPath.WALK,stone)==ToolRay.Cell(2,0))
    check(ToolRay.smartMine(.5,1.72,1.0,0.0,1.0,MiningPath.WALK,stone)==ToolRay.Cell(2,1))
    for(path in MiningPath.entries){
        for(value in listOf(Double.NaN,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY)){
            check(ToolRay.smartMine(.5,1.0,1.0,value,1.0,path,stone)==null)
            check(ToolRay.smartMine(.5,1.0,1.0,0.0,value,path,stone)==null)
        }
        check(ToolRay.smartMine(.5,1.0,0.0,0.0,1.0,path,stone)==null)
        // The diagonal fishing route must still stop just inside the
        // second moss cell. A held thumb cannot extend the ray.
        val ledge=mutableSetOf(ToolRay.Cell(370,6),ToolRay.Cell(369,6),ToolRay.Cell(369,7))
        fun coast()=ToolRay.smartMine(371.5,5.279,-.32,.24,.40,path){ x,y ->
            if(ToolRay.Cell(x,y) in ledge)Tile.MOSS else Tile.AIR
        }
        for(x in 370 downTo 369){
            val next=checkNotNull(coast())
            check(next==ToolRay.Cell(x,6) && ledge.remove(next))
        }
        check(coast()==null && ledge.size==1)
    }
    checkLaneEdges()
    checkEarnedShaft()
    println("SMART_PICK_PASS $samples shaft samples, 50 tunnel bearings, blocked faces, free angles and quiet releases")
}

/** Keep the preview and work ray aligned through a one-pixel tremor.
 * A small variation on the first sample is still an intentional free angle. */
private fun checkLaneEdges() {
    var samples=0
    for((w,h) in listOf(320 to 520,640 to 320,1080 to 2424,2076 to 2152,2152 to 2076))
        for(mirror in listOf(false,true))for(fixed in listOf(false,true)) {
            val pad=MobileInput()
            val r=minOf(w,h)/12.0
            val sx=w*(if(mirror).2 else .8);val sy=h*.78
            pad.configure(w.toDouble(),h.toDouble(),r,mirrored=mirror,fixed=fixed,dragAnywhere=true)
            pad.armMining(true,true)
            check(pad.down(7,sx,sy))
            fun aim(x:Double,y:Double):MobileIntent {
                check(pad.move(7,sx+r*x,sy+r*y))
                return pad.snapshot()
            }
            val wall={ x:Int,y:Int -> if(x==2 && y in 0..1)Tile.STONE else Tile.AIR }
            fun cut(p:MobileIntent,path:MiningPath)=
                ToolRay.smartMine(.5,1.0,p.aimX,p.aimY,1.0,path,p.pickLane,wall)
            val upper=ToolRay.Cell(2,0);val lower=ToolRay.Cell(2,1)
            check(cut(aim(1.0,-.14),MiningPath.SINGLE)==upper)
            repeat(20){i->
                val d=if(i%2==0).12 else .14
                val p=aim(1.0,-d)
                check(p.mineRequested && p.aimY<0 && kotlin.math.abs(p.aimY/p.aimX+d)<1e-9)
                check(cut(p,MiningPath.SINGLE)==lower && cut(p,MiningPath.FREE)==upper)
                check(p.directTap(WorldPoint(2.5,.5),.5,1.0)?.pickLane==ToolRay.PickLane.NONE)
                check(pad.snapshot()==p)
                samples++
            }
            check(cut(aim(1.0,-.17),MiningPath.SINGLE)==upper)
            check(cut(aim(1.0,.19),MiningPath.WALK)==upper)
            check(cut(aim(1.0,.22),MiningPath.WALK)==upper)
            check(cut(aim(1.0,.25),MiningPath.WALK)==lower)
            val shaft={ x:Int,y:Int -> if(x!= -1 || y==3)Tile.STONE else Tile.AIR }
            fun dig(p:MobileIntent)=ToolRay.smartMine(-.01,.5,p.aimX,p.aimY,1.0,
                MiningPath.SINGLE,p.pickLane,shaft)
            check(dig(aim(.12,1.0))==ToolRay.Cell(-1,3))
            check(dig(aim(.14,1.0))==ToolRay.Cell(-1,3))
            check(dig(aim(.14,-1.0))==ToolRay.Cell(0,0)) // reversal resets the cone
            check(dig(aim(.12,1.0))==ToolRay.Cell(-1,3))
            check(!aim(0.0,0.0).mineRequested)
            check(dig(aim(.14,1.0))==ToolRay.Cell(0,0))
            check(cut(aim(1.0,-.12),MiningPath.SINGLE)==lower)
            check(pad.up(7) && pad.down(7,sx,sy))
            check(cut(aim(1.0,-.14),MiningPath.SINGLE)==upper)
            val d=aim(-.32,.24)
            check(d.pickLane==ToolRay.PickLane.NONE)
        }
    println("PICK_EDGE_PASS $samples held samples, tunnel and shaft turns, raw bearings, neutral and re-grip")
}

private fun checkEarnedShaft() {
    val world=Sandbox.begin(-19)
    repeat(20){world.tick()}
    fun cut(path:MiningPath,tx:Int,ty:Int,vertical:Boolean) {
        val kind=world.tile(tx,ty)
        val ticks=world.requiredMiningTicks(kind)
        check(ticks>0)
        val aim=WorldAimMemory()
        repeat(ticks){i ->
            val drift=if(i%2==0)-.12 else .14
            val dx=if(vertical)drift else 1.0
            val dy=if(vertical)1.0 else drift
            aim.steer(WorldPoint(dx,dy),i.toLong(),i>0)
            val cell=ToolRay.smartMine(world.x,world.y,dx,dy,1.0,path,aim.pickLane,world::tile)
            check(cell==ToolRay.Cell(tx,ty)) { "Expected ($tx,$ty) on tick $i, found $cell" }
            check(world.workMine(tx,ty)==if(i==ticks-1)MineResult.MINED else MineResult.WORKING)
            world.tick()
        }
    }
    for(y in 4..13) {
        cut(MiningPath.SINGLE,-1,y,true)
        repeat(20){world.tick()}
    }
    check(world.count(Tile.LUMEN)==1 && world.count(Tile.STONE)==4)
    val head=world.tile(0,12)
    val floor=world.tile(0,14)
    cut(MiningPath.SINGLE,0,13,false)
    check(head==Tile.STONE && world.tile(0,12)==head && world.tile(0,14)==floor)
    cut(MiningPath.WALK,0,12,false)
    check(world.tile(0,14)==floor && world.count(Tile.STONE)==6)
    val reopened=Sandbox.decode(world.encode())
    check(reopened.tile(0,12)==Tile.AIR && reopened.tile(0,13)==Tile.AIR)
    check(reopened.count(Tile.STONE)==6 && reopened.count(Tile.LUMEN)==1)
    repeat(9){reopened.tick(Input(1))}
    check(reopened.x>0.0 && reopened.tile(0,14)==floor)
}
