// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.*
import kotlin.math.*

/** A cursor can point at one existing Rust offer. Scenery alone has no action. */
internal class SmartGrove private constructor(val road:WaterRoad,val side:Int) {
    private val p=road.roots!!.p
    val column=p[15]
    val row=p[16]-1
    val logs=p[17]==5
    val revision=p[1]

    fun sameStem(other:SmartGrove)=road.session==other.road.session &&
        column==other.column && row==other.row && p[22]==other.p[22] &&
        p[17]==other.p[17] && p[18]==other.p[18]

    companion object {
        fun pick(road:WaterRoad?,input:MobileIntent,x:Double,y:Double,smart:Boolean,
                 tool:Tile,armed:Boolean,tile:(Int,Int)->Tile):SmartGrove? {
            if(!smart || armed || tool!=Tile.AIR || !input.aimActive || input.locked ||
                road==null || !road.expedition || road.session<=0)return null
            val point=input.point ?: return null
            val page=road.roots ?: return null
            val p=page.p
            if(page.page!=1 || p.size!=28 || p[0]!=RootsPanel.QUERY || p[7]<=0 ||
                p[9] !in 1..2 || p[18] !in 1..20)return null
            val height=when(p[17]){
                2->4
                3->6
                5->1
                else->return null
            }
            val verb=if(height==1)125 else 124
            if(verb==124 && (p[24]<=0 || p[20] !in 1..7 || p[19] !in 1..p[20]))return null
            val side=(6..9).firstOrNull { page.verb(it)==verb } ?: return null
            val col=p[15]
            val ground=p[16]
            if(!x.isFinite() || !y.isFinite() || !point.x.isFinite() || !point.y.isFinite())return null
            // Pinned direct touch is exact even with Smart Cursor enabled. For a
            // stick, intersect the trunk before the end of the chosen direction.
            val hitY=when {
                point.column==col -> point.y
                !input.smart -> return null
                floor(x).toInt()==col -> if(point.y<y && abs(input.aimX)<.2)y-1 else return null
                else -> {
                    val t=(col+.5-x)/(point.x-x)
                    if(t !in 0.0..1.0)return null
                    y+(point.y-y)*t
                }
            }
            if(hitY<ground-height || hitY>=ground || !hitY.isFinite())return null
            fun visible(row:Int):Boolean {
                if(col==floor(x).toInt() && row==floor(y).toInt())return tile(col,row)==Tile.AIR
                return ToolRay.exact(x,y,WorldPoint(col+.5,row+.5),false,tile)!=null
            }
            val hit=floor(hitY).toInt()
            if(!visible(ground-1) || hit!=ground-1 && !visible(hit))return null
            return SmartGrove(road,side)
        }
    }

    /** Remaining cuts use the live trunk HP. A mint pickup chevron replaces the bar for logs. */
    fun draw(b:LumenQuadBatch,cx:Double,cy:Double,mx:Float,my:Float,u:Float) {
        if(u<=0 || !b.canFitScene(if(logs)5 else p[20]+1))return
        val x=mx+(column+.5-cx).toFloat()*u
        val y=my+(row-.28-cy).toFloat()*u
        val q=max(1f,u*.065f)
        if(logs) {
            for(i in -2..2) {
                val top=y-abs(i)*q
                b.rect(x+(i-.5f)*q,top,x+(i+.5f)*q,top+q*2,0xff88ffe3.toInt())
            }
        } else {
            val step=max(3*q,u*1.28f/p[20])
            val left=x-step*p[20]*.5f
            b.rect(left-q,y-q,2*x-left+q,y+q*3,0xff291b34.toInt())
            repeat(p[20]) { i ->
                val a=left+i*step
                b.rect(a+q*.25f,y,a+step-q*.25f,y+q*2,if(i<p[19])0xffffce74.toInt() else 0xff78506a.toInt())
            }
        }
    }
}

/** One press owns either an ordinary tool or one stem until release. Losing
 * sight, breaking the axe, or felling a tree must never start mining behind it. */
internal class GroveGrip {
    var blocks=false
        private set
    private var held=false
    private var stem:SmartGrove?=null
    private var retry=0L

    fun poll(pressed:Boolean,tap:Boolean,shown:SmartGrove?,current:SmartGrove?,tick:Long,auto:Boolean):SmartGrove? {
        if(!pressed || tap){
            held=false
            stem=null
            blocks=pressed && (shown!=null || current!=null)
            return shown?.takeIf { pressed && current!=null && it.sameStem(current) && it.revision==current.revision }
        }
        if(!held){
            held=true
            stem=current
            blocks=current!=null
            retry=tick
        }
        val claim=stem ?: return null
        if(current==null || !claim.sameStem(current)) {
            stem=null
            return null
        }
        if(tick<retry)return null
        // Bound retries. Rust alone admits a bite and sets the actual axe cadence.
        retry=if(auto && !current.logs)tick+4 else Long.MAX_VALUE
        return current
    }
}
