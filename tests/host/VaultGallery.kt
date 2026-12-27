// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.CaveLight
import com.shamelessabyss.vesperwake.core.Tile
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.ceil

private const val W=240
private const val H=160
private const val U=52f

// Tiny walks from footpaths/vault.rs. Only the two sampled rows beside
// the opening matter here. Each row gives the west and east C4 bytes,
// then the three RRT1 faces. The shaft is dry. Installed lamps are absent.
private class Shaft(val seed:Long,val x:Int,val y:Int,val family:Int,val tick:Long,
                    val upper:IntArray,val lower:IntArray) {
    private val cells=IntArray(12){3}
    private val field=ByteArray(24)
    private val faces=IntArray(112)

    init {
        cells[1]=0
        for((r,row) in listOf(upper,lower).withIndex()) {
            for(c in 0..2) {
                val at=(1+r)*3+c
                val raw=when(c){0->row[0];2->row[1];else->0}
                cells[at]=raw and 7
                field[at]=raw.toByte()
                val offset=11+r
                faces[(7+c)*7+offset/4]=row[c+2] shl ((offset%4)*8)
            }
        }
    }
    private val light=CaveLight.sampleTiles(x-1,y-2,3,4,x,y,{_,_->false}) { a,b ->
        if(a in x-1..x+1 && b in y-2..y+1)Tile.entries[cells[(b-y+2)*3+a-x+1]] else Tile.STONE
    }

    // Reconstruct only the visual inputs. Revision and player subcell
    // offsets are immaterial to this fixed crop. No claim is attempted.
    fun paint(spent:Boolean,tier:Int):BooleanArray {
        val v=checkNotNull(VaultSign.read(IntArray(28).apply {
            this[0]=0x564c5431
            this[2]=family
            this[3]=if(spent)0 else VaultSign.TAKE
            this[7]=if(spent)6 else 4
            this[8]=x
            this[9]=y
            this[10]=family-1
            this[11]=2
            this[12]=if(family==1)0 else 2
        })).art
        check(light.at(x,y)==4 && light.at(x,y-1)==3)
        val hud=LumenQuadBatch.HUD_RESERVE
        val later=LumenQuadBatch.ENCOUNTER_RESERVE
        val fine=tier>=1600
        val room=if(fine)64 else 32
        val b=LumenQuadBatch(hud+later+384+room,hud)
        b.holdForLater(later)
        val u=if(fine)U else U/2
        VaultMasonry.draw(b,v,cells,field,light,faces,x-1,y-2,3,x+.5,y+.25,
            W/2-1.5f*u,58f-1.55f*u,u,tier)
        val n=b.count
        val expected=if(family==3) room*9/16 else room
        check(n==expected) { "Tiny $seed expected $expected wall quads at tier $tier, got $n" }
        check(b.canFitScene(384))
        v.draw(b,x+.5,y-.45,W/2f,58f,u,tick,false)
        check(b.count-n in 1..Drystone.LIMIT && b.attempted==b.count && b.dropped==0)
        // Sample pixel centres just as the sheet does. Do not include any
        // coffer or crest commands in the allowed wall mask.
        val mask=BooleanArray(W*H)
        fun edge(k:Int)=ceil(b.floats[k]-.5f).toInt()
        for(i in 0 until n) {
            val j=i*16
            for(row in edge(j+1) until edge(j+3))for(col in edge(j) until edge(j+2)) {
                check(col !in (W/2-u/2).toInt() until (W/2+u/2).toInt())
                mask[row*W+col]=true
            }
        }
        return mask
    }
}

fun main() {
    val image=ImageIO.read(File("docs/horizon/vault-masonry.png"))
    check(image.width==4*W && image.height==3*H)
    val shafts=listOf(
        Shaft(101,25,15,1,634,intArrayOf(139,139,12,16,12),intArrayOf(139,139,12,16,13)),
        Shaft(142,111,25,2,1636,intArrayOf(147,147,13,16,12),intArrayOf(35,147,13,16,13)),
        Shaft(-716092311,-41,4,3,1312,intArrayOf(140,140,11,17,11),intArrayOf(139,139,11,17,11))
    )
    for((row,site) in shafts.withIndex()) {
        check(site.paint(false,800).contentEquals(site.paint(true,800)))
        val wall=site.paint(false,2048)
        check(wall.contentEquals(site.paint(true,2048)))
        var changed=0
        var claimed=0
        for(i in wall.indices) {
            val x=i%W
            val y=row*H+i/W
            val open=image.getRGB(x,y)
            val carved=image.getRGB(x+W,y)
            val spent=image.getRGB(x+2*W,y)
            val empty=image.getRGB(x+3*W,y)
            check((open!=carved)==(spent!=empty))
            if(open!=carved) {
                check(wall[i]) { "Unexpected edit on seed ${site.seed} at ($x,$y)" }
                changed++
            }
            if(open!=spent || carved!=empty) {
                check(x in 94 until 146 && open==carved && spent==empty)
                claimed++
            }
        }
        val covered=wall.count { it }
        check(changed==covered && claimed>0)
        println("Tiny ${site.seed}  $changed/$covered wall pixels  $claimed claim pixels")
    }
}
