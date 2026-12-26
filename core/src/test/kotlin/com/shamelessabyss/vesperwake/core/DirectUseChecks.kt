// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

/** Android splits the world and the Use button, then reports all active
 * lower thumbs again in ACTION_POINTER_UP. Replay those ownership changes. */
internal fun checkDirectUseOwnership() {
    var cases=0
    for((width,height) in listOf(320 to 520,640 to 320,1080 to 2424,2076 to 2152,2152 to 2076)){
        for(mirror in listOf(false,true)){
            val w=width.toDouble()
            val h=height.toDouble()
            val u=minOf(w,h)/20
            val pad=MobileInput()
            pad.configure(w,h,u,mirrored=mirror)
            val touch=WorldContact()
            // Spawn with Auto Mine on. Idle, Aim Only and an explicit
            // button taking over an existing hold cannot synthesize a tap.
            pad.armMining(true,automatic=true)
            check(!pad.snapshot().mineRequested && !touch.holdingUse(1000))
            val px=(w*.5-u*1.5).toFloat()
            val py=(h*.5-u*1.25).toFloat()
            check(touch.down(1,px,py,100,allowUse=false))
            check(!touch.holdingUse(890) && !touch.up(1,900,true))
            check(touch.down(1,px,py,930,allowUse=false))
            check(!touch.up(1,945))
            val move=if(mirror).8*w else .2*w
            val aim=w-move
            check(pad.down(0,move,.8*h) && pad.move(0,move-u,.8*h))
            check(pad.down(1,aim,.8*h) && pad.move(1,aim+u,.8*h))
            val lower=pad.snapshot()
            check(lower.moveAxis<0 && lower.aimX>0 && lower.mineRequested)
            for(elapsed in listOf(0L,1L,60L,WorldContact.HOLD_MS-1)){
                check(pad.downSpare(31,px.toDouble(),py.toDouble()))
                check(touch.down(31,px,py,1000,steady=true))
                val point=checkNotNull(touch.project(0,(w/2).toFloat(),(h/2).toFloat(),.5,7.28,u.toFloat()))
                check(!touch.holdingUse(1000+elapsed))
                check(touch.up(31,1000+elapsed) && !touch.up(31,1000+elapsed))
                check(pad.up(31))
                val use=checkNotNull(pad.snapshot().directTap(point,.5,7.28))
                check(use.mineRequested && use.point===point && !use.smart && !use.locked)
                check(use.aimX<0 && use.aimY<0 && use.aimStick==null)
                check(abs(use.aimX*use.aimX+use.aimY*use.aimY-1)<1e-9)
                check(use.moveAxis==lower.moveAxis && pad.snapshot()==lower)
                cases++
            }
            // Use the ordinary starter terrain under opposing aim. Only the
            // tapped moss goes into inventory, including after reopening.
            val game=Sandbox.begin(17)
            repeat(40){game.tick()}
            val left=kotlin.math.floor(game.x).toInt()-1
            val floor=(0..20).first { game.tile(left,it)==Tile.MOSS }
            val point=WorldPoint(left+.5,floor+.5)
            val use=checkNotNull(lower.directTap(point,game.x,game.y))
            check(use.aimX<0 && lower.aimX>0)
            val cell=checkNotNull(ToolRay.exact(game.x,game.y,checkNotNull(use.point),true,game::tile))
            check(cell.x==left && cell.y==floor)
            check(game.workMine(cell.x,cell.y)==MineResult.MINED)
            val reopened=Sandbox.decode(game.encode())
            check(reopened.count(Tile.MOSS)==1 && reopened.tile(left,floor)==Tile.AIR)
            // A long press begins on the boundary, never again at release.
            check(touch.down(31,px,py,1200))
            check(touch.holdingUse(1200+WorldContact.HOLD_MS))
            check(!touch.up(31,1200+WorldContact.HOLD_MS) && !touch.holdingUse(1800))
            check(touch.down(31,px,py,2000))
            touch.disarm() // switching modes, tools, or tapping Use
            check(!touch.holdingUse(2500) && !touch.up(31,2500,true))
            check(touch.down(31,px,py,2600))
            touch.disarm()
            check(!touch.up(31,2601))
            // Pinch disowns a long hold before another frame can consume it.
            check(touch.down(4,px,py,3000) && touch.holdingUse(3200))
            check(!touch.down(5,px,py,3201) && !touch.holdingUse(3202))
            check(!touch.up(5,3203) && !touch.up(4,3204))
            // Steering Use or cycling profiles retires the original direct touch.
            // The pinch still owns all upper fingers until the last one lifts.
            check(touch.down(31,px,py,3300))
            touch.retire()
            check(!touch.holdingUse(3600))
            check(!touch.down(4,px,py,3610))
            check(!touch.up(31,3620,true))
            check(!touch.down(31,px,py,3630))
            check(!touch.up(4,3640) && !touch.up(31,3650))
            touch.reserve(0)
            check(!touch.down(1,px,py,3700))
            check(!touch.up(1,3710) && !touch.up(0,3720))
            check(touch.down(1,px,py,3730) && touch.up(1,3740))
            // Same rearm sequence MobileHud.mining uses at Aim mode change.
            pad.armMining(false)
            pad.setMineHeld(false)
            pad.armMining(true,automatic=true)
            check(pad.snapshot().aimActive && !pad.snapshot().mineRequested)
            check(pad.move(1,aim+u*.9,.8*h) && !pad.snapshot().mineRequested)
            check(pad.move(1,aim,.8*h) && pad.move(1,aim+u,.8*h))
            check(pad.snapshot().mineRequested && pad.snapshot().moveAxis<0)
            check(lower.directTap(WorldPoint(Double.NaN,1.0),.5,7.28)==null)
        }
    }
    println("DIRECT_USE_PASS $cases fast releases with concurrent thumbs, mirrored controls, Aim Only, holds, pinch and recenter")
}
