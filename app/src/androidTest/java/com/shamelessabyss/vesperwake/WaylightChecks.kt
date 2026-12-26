// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.*
import kotlin.math.floor

/** Feed the ordinary soil -> shadow path. Surface heights and lighting
 * are real core samples. The classified materials stand in for C4. */
internal object WaylightChecks {
    private const val COLS=13
    private const val ROWS=11
    private const val AIR=5
    private const val BED=6*COLS+6
    private val panel=RootsPanel(0,IntArray(28),IntArray(0),IntArray(112))

    private fun location(wet:Boolean):Sandbox {
        if(!wet) return Sandbox.begin(12)
        for(seed in 0L..7L) {
            val g=Sandbox.begin(seed)
            repeat(128) {
                val x=floor(g.x).toInt()
                if(g.isGrounded && g.groundElevation(x+1)>g.groundElevation(x)) return g
                g.tick(Input(1))
            }
        }
        error("No test bank")
    }

    private class Bank(wet:Boolean,val lip:Int,val neighbor:Int) {
        val world=location(wet)
        val x=floor(world.x).toInt()
        val y=world.groundElevation(x)
        val left=x-6
        val top=y-6
        val strata=checkNotNull(StrataWindow().sample(world,left,COLS))
        val light=CaveLight.sample(world,left,top,COLS,ROWS)
        val cells=IntArray(COLS*ROWS)
        val geo=ByteArray(2*cells.size)
        init {
            check(light.at(x,y-1)>0 && light.at(x+1,y-1)>0)
            tile(BED,lip)
            tile(BED+1,neighbor)
        }
        fun tile(i:Int,tag:Int) {
            cells[i]=tag and 7
            geo[i]=tag.toByte()
        }
        fun stage(b:LumenQuadBatch,time:Long=0L,u:Float=32f) {
            panel.soil(b,6.5f*u,5.5f*u,x+.5,y-.5,u,x+.5,y-.75,cells,COLS,ROWS,left,top,time,geo)
        }
        fun draw(b:LumenQuadBatch,c:IntArray=cells,l:LightField?=light,
                 u:Float=32f,ox:Float=0f,oy:Float=0f) {
            b.waylights.draw(b,c,COLS,left,top,l,strata,ox,oy,u,1024,900)
        }
        fun paint(time:Long=0L,u:Float=32f,offset:Float=0f):LumenQuadBatch {
            val b=LumenQuadBatch(1536,320)
            stage(b,time,u)
            draw(b,u=u,ox=offset,oy=offset)
            check(b.count<=Waylights.LIMIT && b.dropped==0)
            return b
        }
    }

    fun verify() {
        val signatures=mutableSetOf<Int>()
        var peak=0
        for(bank in listOf(Bank(false,58,35),Bank(true,58,8),Bank(true,25,8))) {
            val still=bank.paint()
            check(still.count in 24..Waylights.LIMIT)
            val again=bank.paint()
            check(still.floats.contentEquals(again.floats))
            val first=still.floats.copyOf(still.count*16)
            signatures.add(first.contentHashCode())
            val integrated=LumenQuadBatch(1536,320)
            bank.stage(integrated)
            Lanternfen.shadow(integrated,bank.cells,COLS,bank.left,bank.top,bank.light,bank.strata,
                0f,0f,32f,1024,900)
            check(integrated.count>=still.count && integrated.dropped==0)
            check(first.contentEquals(integrated.floats.copyOf(first.size)))
            val translated=bank.paint(offset=4f)
            var moved=false
            for(i in first.indices) {
                if(i%16<4) check(kotlin.math.abs(first[i]+4f-translated.floats[i])<.001f)
                else check(first[i]==translated.floats[i])
            }
            for(time in 0L..80L step 10L) for(unit in listOf(12f,32f,56f)) {
                val view=bank.paint(time,unit)
                peak=maxOf(peak,view.count)
                if(unit==32f && !view.floats.contentEquals(still.floats)) moved=true
                for(i in 0 until view.count) {
                    check(view.flags[i]==0)
                    val j=i*16
                    val xy=view.floats
                    check(xy[j]<xy[j+2] && xy[j+1]<xy[j+3])
                    check(xy[j]>=6*unit && xy[j+2]<=8*unit+.001f)
                    check(xy[j+1]>=AIR*unit && xy[j+3]<=7*unit)
                }
            }
            check(moved)
            val tight=LumenQuadBatch(320,320-Waylights.LIMIT+1)
            bank.stage(tight)
            bank.draw(tight)
            check(tight.count==0 && tight.dropped==0)
            val b=LumenQuadBatch(1536,320)
            bank.stage(b)
            b.clear()
            bank.draw(b)
            bank.stage(b)
            bank.draw(b,c=bank.cells.copyOf())
            bank.draw(b)
            bank.stage(b)
            bank.draw(b,l=null)
            bank.stage(b)
            bank.draw(b,l=CaveLight.sample(bank.world,bank.left+1,bank.top,COLS,ROWS))
            check(b.count==0 && b.dropped==0)
            val edge=bank.geo[BED+1].toInt()
            bank.tile(BED+1,edge and 7)
            check(bank.paint().count==0)
            bank.tile(BED+1,edge)
            bank.tile(BED+1-COLS,3)
            check(bank.paint().count==0)
            bank.tile(BED+1-COLS,0)
            if(edge==8) {
                bank.geo[bank.cells.size+BED+1]=64
                check(bank.paint().count==0)
            } else {
                bank.tile(BED+1,36)
                bank.cells[BED+1]=3 // ore masked as stone
                check(bank.paint().count==0)
            }
        }
        // At the first upward tick a five-column lip can all be lit.
        // Exercise the maximum of four mineral strokes around one sign.
        val ridge=Bank(false,58,35)
        for(i in -2..2) if(i!=0) ridge.tile(BED+i,35)
        val g=ridge.world
        repeat(10) { g.tick() }
        g.tick(Input(jump=true))
        if(floor(g.y).toInt()==ridge.y-1) g.tick()
        check(floor(g.y).toInt()==ridge.y-2)
        val all=LumenQuadBatch(1536,320)
        panel.soil(all,208f,176f,g.x,g.y,32f,g.x,g.y,ridge.cells,COLS,ROWS,ridge.left,ridge.top,0,ridge.geo)
        ridge.draw(all,l=CaveLight.sample(g,ridge.left,ridge.top,COLS,ROWS,true))
        check(all.count in 55..Waylights.LIMIT && all.dropped==0)
        peak=maxOf(peak,all.count)

        // Same light geometry and a lit bank, but the actual adjacent
        // target is one step outside the lantern. Nothing should be drawn.
        val dark=Bank(false,58,35)
        val scout=dark.world
        repeat(64) { if(floor(scout.x).toInt()>dark.x-3) scout.tick(Input(-1)) }
        val shade=CaveLight.sample(scout,dark.left,dark.top,COLS,ROWS,true)
        check(shade.at(dark.x,dark.y-1)>0 && shade.at(dark.x+1,dark.y-1)==0)
        val b=LumenQuadBatch(1536,320)
        dark.stage(b)
        dark.draw(b,l=shade)
        check(b.count==0)
        check(signatures.size==3)
        println("WAYLIGHTS_PASS three terrain signs, real light, camera translation, stillness, edited and masked faces, stale frames, peak $peak")
    }
}
