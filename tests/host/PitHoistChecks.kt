// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.CaveLight
import com.shamelessabyss.vesperwake.core.LightField
import com.shamelessabyss.vesperwake.core.Tile
import kotlin.math.floor

/** Reproduce the Tiny 142 landing and C4, WAY1 and HZN1 samples from the
 * held-pick route. The lip is fifteen rows above the disclosed floor. */
private class Pit(val x:Int=42,val y:Int=17,val step:Int=0) {
    val left=x-8
    val top=y-7
    val px=x+.5+step
    val py=y-.754
    var tier=8192
    var tick=0L
    val way=IntArray(28).apply { this[0]=SitePage.MAGIC;this[1]=128;this[2]=8;this[17]=x;this[18]=y }
    val mark=IntArray(28).apply {
        this[0]=HorizonWindow.MAGIC;this[1]=128;this[2]=128;this[18]=x;this[19]=y-15
        this[24]=128;this[26]=128
    }
    val trail=IntArray(28).apply { this[10]=23;this[16]=y-15;this[27]=0x54524c31 }
    val wild=IntArray(28).apply { this[0]=0x574c4431;this[24]=1 }
    val panel=IntArray(28).apply { this[0]=RootsPanel.QUERY;this[2]=1;this[7]=100 }
    val walls=IntArray(112)
    val terrain=IntArray(17*13)
    val field=ByteArray(terrain.size*2)
    fun at(side:Int,rise:Int)=(7-rise)*17+8+side
    fun tile(side:Int,rise:Int,id:Int,tag:Int=id) {
        terrain[at(side,rise)]=id
        field[at(side,rise)]=tag.toByte()
    }
    fun back(side:Int,rise:Int,face:Int) {
        val r=13-rise
        val index=(8+side-step)*7+r/4
        val shift=(r%4)*8
        walls[index]=(walls[index] and (255 shl shift).inv()) or (face shl shift)
    }
    init {
        for(side in -8..8)for(h in -5..7)
            if(h<=0 || side !in -3..3 || h>3 && side!=0)tile(side,h,3,35)
        for(side in listOf(-2,2)) {
            tile(side,3,3)
            back(side,1,18)
            back(side,2,18)
        }
    }
    fun lantern()=CaveLight.sampleTiles(left,top,17,13,floor(px).toInt(),floor(py).toInt()){ c,r ->
        val i=c-left
        val j=r-top
        if(i in 0..16 && j in 0..12)Tile.entries[terrain[j*17+i]] else Tile.STONE
    }
    fun draw(light:LightField?=lantern(),room:Int=1024,offset:Float=0f,art:Boolean=true,
             u:Float=32f,geo:ByteArray?=field):LumenQuadBatch {
        val sites=SitePage().sample(1L,1L){way.copyInto(it);true}
        val marks=HorizonWindow().sample(1L,1L,x,1L,way[1]){mark.copyInto(it);true}
        val road=WaterRoad(trail,1L,wild,RootsPanel(0,panel,IntArray(0),walls),sites=sites,landmarks=marks)
        val hold=LumenQuadBatch.ENCOUNTER_RESERVE
        val b=LumenQuadBatch(hold+room+64,64)
        b.holdForLater(hold)
        b.artReady=art
        PitHoist.draw(b,road,terrain,geo,light,left,top,17,px,py,offset,0f,u,tick,tier)
        check(b.count==b.attempted && b.dropped==0 && b.criticalDrops==0 && b.count<=32)
        for(i in 0 until b.count) {
            val k=i*16
            val l=b.floats[k]-offset
            val r=b.floats[k+2]-offset
            check(b.flags[i]==0 && l<r && b.floats[k+1]<b.floats[k+3])
            check(l>=6*u && r<=7*u || l>=10*u && r<=11*u)
            check(b.floats[k+1]>=5*u && b.floats[k+3]<=7*u)
        }
        return b
    }
}

private fun LumenQuadBatch.pitInk()=floats.copyOf(16*count)

fun main() {
    val pit=Pit()
    val still=pit.draw()
    check(still.count==32 && still.pitInk().contentEquals(pit.draw().pitInk()))
    check(pit.draw(room=407).count==0 && pit.draw(room=408).count==24)
    check(pit.draw(room=415).count==24 && pit.draw(room=416).count==32)
    check(pit.draw(u=11f).count==0 && pit.draw(u=12f).count==32)
    check(pit.draw(art=false).count==0 && pit.draw(geo=null).count==0 && pit.draw(geo=ByteArray(221)).count==0)
    check(pit.draw(null).count==0 && pit.draw(LightField(pit.left,pit.top,17,13,ByteArray(221))).count==0)
    check(pit.draw(LightField(pit.left+1,pit.top,17,13,ByteArray(221){4})).count==0)
    val pan=pit.draw(offset=-37.5f)
    for(i in still.pitInk().indices) {
        val offset=if(i%16==0 || i%16==2)37.5f else 0f
        check(pan.floats[i]==still.floats[i]-offset)
    }
    check(Pit(-154,-24).draw().pitInk().contentEquals(still.pitInk()))
    val west=Pit(step=-3).draw()
    check(west.count==16 && (0 until west.count).all { west.floats[16*it]<7*32 })
    val blocked=Pit().apply { tile(1,1,3) }
    check(blocked.draw(LightField(blocked.left,blocked.top,17,13,ByteArray(221){6})).count==16)
    val phases=HashSet<Int>()
    for(i in 0L..144L step 18L) {
        pit.tick=i
        phases.add(pit.draw().pitInk().contentHashCode())
    }
    check(phases.size==8 && pit.draw().pitInk().contentEquals(still.pitInk()))
    pit.tier=800
    val plain=pit.draw()
    pit.tick=39
    check(plain.count==24 && plain.pitInk().contentEquals(pit.draw().pitInk()))
    // A stale restoration flag cannot draw over a removed or submerged part.
    fun hidden(edit:Pit.()->Unit)=check(Pit().apply(edit).draw().count==0)
    hidden { mark[2]=0 }
    hidden { mark[24]=0 }
    hidden { mark[18]++ }
    hidden { mark[19]=y }
    hidden { way[2]=0 }
    hidden { trail[27]=0 }
    hidden { panel[7]=0 }
    hidden { wild[14]=3 }
    hidden { wild[26]=90 }
    for(s in listOf(-2,2)) {
        hidden { tile(s,3,0) }
        hidden { tile(s,3,3,35) }
        hidden { tile(s,0,0) }
        hidden { tile(s,0,4) }
        hidden { tile(s,0,4,35) }
        for(h in 1..2) {
            hidden { back(s,h,17) }
            hidden { back(s,h,23) }
            hidden { tile(s,h,0,8) }
            hidden { tile(s,h,3) }
        }
        // Concealed fleck, exposed natural seam and ordinary footing must
        // have identical silhouettes. Never advertise an ore with a fitting.
        for(id in 3..4)check(Pit().apply { tile(s,0,id,36) }.draw().pitInk().contentEquals(still.pitInk()))
    }
    println("Pit hoist passed: 24/32 pair, 16 by west face, 8 phases, dismantle and hidden guards")
}
