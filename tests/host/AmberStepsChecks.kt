// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.CaveLight
import com.shamelessabyss.vesperwake.core.LightField
import com.shamelessabyss.vesperwake.core.Tile
import kotlin.math.floor

/** Unified Tiny 12. The public route reaches HZN1 slot 1 at (267,-6)
 * and WAY1 code '2' at (267,64). Reproduce only the chapel's inner bay. */
private class Chapel(val x:Int=267,val y:Int=64) {
    val cols=17
    val rows=13
    val left=x-8
    val top=y-7
    var px=x+.54
    var py=y-.753
    var tick=0L
    var tier=8192
    var offset=0f
    val field=ByteArray(cols*rows*2)
    val terrain=IntArray(cols*rows)
    val wild=IntArray(28).apply { this[0]=0x574c4431 }
    val trail=IntArray(28).apply { this[10]=23;this[16]=-6;this[27]=0x54524c31 }
    val way=IntArray(28).apply { this[0]=0x57415931;this[1]=2;this[2]=2;this[5]=x;this[6]=y }
    val mark=IntArray(28).apply { this[0]=0x485a4e31;this[1]=2;this[6]=x;this[7]=y-70;this[24]=2;this[26]=2 }
    init {
        for(i in terrain.indices) {
            val dx=kotlin.math.abs(i%cols-8)
            val z=7-i/cols
            if(dx>2 || z<=0 || z>3 && dx>1 || z>4 && dx>0) {
                field[i]=35
                terrain[i]=3
            }
        }
    }
    fun at(dx:Int,rise:Int)=(7-rise)*cols+8+dx
    fun lantern()=CaveLight.sampleTiles(left,top,cols,rows,floor(px).toInt(),floor(py).toInt()){c,r->
        val u=c-left
        val v=r-top
        if(u in 0 until cols && v in 0 until rows)Tile.entries[terrain[v*cols+u]] else Tile.STONE
    }
    fun draw(light:LightField?=lantern(),room:Int=1024):LumenQuadBatch {
        val page=SitePage().sample(1L,1L){way.copyInto(it);true}
        val landmarks=HorizonWindow().sample(1L,1L,x,1L,way[1]){mark.copyInto(it);true}
        val road=WaterRoad(trail,1L,wild,sites=page,landmarks=landmarks)
        val b=LumenQuadBatch(room)
        AmberSteps.draw(b,road,terrain,field,light,left,top,cols,px,py,offset,0f,32f,tick,tier)
        check(b.count==b.attempted && b.dropped==0 && b.criticalDrops==0)
        check(b.count<=if(tier<1600)72 else 136) { "tier $tier used ${b.count}" }
        for(i in 0 until b.count){
            val p=i*16
            check(b.flags[i]==0)
            check(b.floats[p] >= offset+6*32 && b.floats[p+2] <= offset+11*32)
            check(b.floats[p+1] >= 4*32 && b.floats[p+3] <= 7*32)
            check(b.floats[p]<b.floats[p+2] && b.floats[p+1]<b.floats[p+3])
        }
        return b
    }
}

private fun equalInk(a:LumenQuadBatch,b:LumenQuadBatch)=a.count==b.count &&
    a.floats.copyOf(a.count*16).contentEquals(b.floats.copyOf(b.count*16))
private fun leftInk(b:LumenQuadBatch)=(0 until b.count).count{b.floats[16*it]<8*32}

fun main() {
    val chapel=Chapel()
    val base=chapel.draw()
    check(base.count>50 && leftInk(base)>14)
    check(equalInk(base,chapel.draw()))
    check(equalInk(base,Chapel(-429,-22).draw()))
    check(!equalInk(base,Chapel().apply{tick=54}.draw()))
    check(equalInk(base,Chapel().apply{field[at(-1,0)]=36}.draw())) // masked ore
    val pan=Chapel().apply{offset=7.5f}.draw()
    check(base.count==pan.count)
    for(i in 0 until base.count*16)check(pan.floats[i]==base.floats[i]+if(i%16==0||i%16==2)7.5f else 0f)
    val light=chapel.lantern()
    val noLight=LightField(chapel.left,chapel.top,17,13,ByteArray(221))
    check(chapel.draw(light=null).count==0 && chapel.draw(noLight).count==0)
    check(chapel.draw(Chapel(266).lantern()).count==0)
    check(chapel.draw(room=455).count==0)
    check(chapel.draw(room=456).count==Chapel().apply{tier=800}.draw().count)
    fun absent(mut:Chapel.()->Unit) { check(Chapel().apply(mut).draw().count==0) }
    absent{way[1]=0;way[2]=0}
    absent{way[2]=0}
    absent{way[6]=mark[7]}
    absent{mark[24]=0}
    absent{mark[6]++}
    absent{trail[27]=0}
    absent{wild[26]=90}
    absent{wild[14]=3}
    absent{px+=5}
    absent{py-=4}
    absent{field[at(0,1)]=8}
    absent{for(dx in -2..2)field[at(dx,0)]=3}
    absent{for(dx in -2..2)terrain[at(dx,0)]=0}
    // Even a bright Lumen beyond a solid wall never reveals a hidden keeper.
    for(tag in listOf(3,8,35)){
        val shut=Chapel().apply {field[at(-1,1)]=tag.toByte();terrain[at(-1,1)]=tag and 7}
        check(leftInk(shut.draw(light))==0)
    }
    val notch=Chapel().apply{terrain[at(-1,0)]=0;field[at(-1,0)]=0}.draw()
    check(leftInk(notch) in 1 until leftInk(base))
    val muted=Chapel().apply{wild[24]=3}.draw()
    val choir=Chapel().apply{wild[24]=3;wild[22]=1}.draw()
    val saint=Chapel().apply{wild[24]=2;wild[22]=1}.draw()
    val sealed=Chapel().apply{wild[24]=3;wild[22]=1;wild[12]=64;wild[23]=1}.draw()
    check(!equalInk(muted,choir) && !equalInk(choir,saint) && !equalInk(choir,sealed))
    check(equalInk(choir,Chapel().apply{wild[24]=3;wild[22]=1;wild[12]=128;wild[23]=1}.draw()))
    // A real pair is paid in Rust. Neither ore, a stale HZN1 snapshot
    // nor the visual presence of two lamps is enough to light the keepers.
    fun pair(t:Int,active:Boolean,west:Int=4,east:Int=4):LumenQuadBatch {
        val c=Chapel().apply {
            tier=t
            for((dx,tile) in listOf(-2 to west,2 to east)){
                terrain[at(dx,3)]=tile and 7
                field[at(dx,3)]=tile.toByte()
            }
            if(active)mark[2]=2
        }
        return c.draw(light)
    }
    for(tier in listOf(800,1600,2048,4096,8192)){
        val lit=pair(tier,true)
        check(!equalInk(lit,pair(tier,false)))
        check(equalInk(lit,pair(tier,true)))
        for(tag in listOf(0,3,36)){
            check(equalInk(pair(tier,true,west=tag),pair(tier,false,west=tag)))
            check(equalInk(pair(tier,true,east=tag),pair(tier,false,east=tag)))
        }
    }
    val peaks=(listOf(800,1600,2048,4096,8192)).map { tier ->
        Chapel().apply{this.tier=tier;wild[24]=2;wild[22]=1;wild[12]=128;wild[23]=1}.draw().count
    }
    println("AMBER_STEPS_PASS arrival=${base.count} tiers=$peaks")
}