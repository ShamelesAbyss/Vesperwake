// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.BuildPattern.Cell
import java.util.zip.CRC32

/** Detached, two-layer selections. The checks never open a slot or change stock. */
internal object BuildPatternChecks {
    fun verify() {
        val rows=intArrayOf(0,258,5,260, 1,6,261,3, 4,0,257,0)
        val plan=checkNotNull(BuildPattern.capture("  Briar / 月 🏡  ",4,3){x,y -> rows[y*4+x]})
        rows.fill(0)
        check(plan.name=="Briar / 月 🏡" && plan.width==4 && plan.height==3)
        check(plan.cells.take(3)==listOf(Cell(0,2,4),Cell(2,2,6),Cell(2,2,1)))
        check(plan.cells.none { it.tile==5 } && Cell(2,1,6) in plan.cells)
        check(plan.cost().contentEquals(intArrayOf(0,2,1,1,2,0,5)))
        val mirror=plan.mirrored()
        check(Cell(3,2,4) in mirror.cells && Cell(1,2,6) in mirror.cells && Cell(1,2,1) in mirror.cells)
        check(mirror.share()!=plan.share())
        val renamed=checkNotNull(plan.renamed("Reed"))
        check(renamed.name=="Reed" && renamed.cells==plan.cells && plan.renamed("  ")==null)

        val partial=plan.compare { cell ->
            when {
                cell.x==1 && cell.y==0 -> if(cell.tile==6)6 else 3
                cell.tile==1 -> 1
                else -> 0
            }
        }
        check(partial.matched==3 && partial.blocked==1)
        check(partial.remaining.contentEquals(intArrayOf(0,0,1,1,2,0,4)))
        check(partial.missing(intArrayOf(0,0,9,Int.MIN_VALUE,1)).contentEquals(intArrayOf(0,0,0,1,1,0,4)))
        check(plan.compare { it.tile }.remaining.all { it==0 })
        check(plan.compare { -1 }.blocked==plan.cells.size)
        check(plan.compare { 0 }.remaining.contentEquals(plan.cost()))

        val all=BuildPattern.builtIns
        check(all.size>=12 && all.distinctBy { it.name }.size==all.size)
        check(all.single { it.name=="Trail cabin" }.cost().contentEquals(intArrayOf(0,0,3,0,0,0,6)))
        val full=checkNotNull(BuildPattern.capture("🌲".repeat(32),25,21) { _,_ -> 260 })
        check(full.cells.size==1050 && full.cost()[4]==525 && full.cost()[6]==525)
        for(source in all+plan+full) {
            val code=source.share()
            check(code.length<=BuildPattern.MAX_CODE && source.mirrored().mirrored().share()==code)
            val copy=checkNotNull(BuildPattern.parse(code))
            check(copy.share()==code && copy.cells==source.cells && copy.name==source.name)
            check(BuildPattern(source.name,source.width,source.height,source.cells.reversed()).share()==code)
        }
        val deck=BuildPattern.capture("Boardwalk",3,1){x,_->if(x==0)6 else 9}!!
        check(deck.hasPlatforms && deck.cost()[6]==3 && deck.share().startsWith("VBP2/"))
        check(BuildPattern.parse(deck.share())?.cells==deck.cells)
        val half=deck.compare { if(it.x==1)9 else 0 }
        check(half.matched==1 && half.remaining[6]==2 && half.missing(IntArray(7){1})[6]==1)
        check(BuildPattern.capture("Overlap",1,1){_,_->265}==null)
        for(id in listOf(1,4,6,9))for(reverse in listOf(true,false)){
            val pair=listOf(Cell(0,0,id),Cell(0,0,9))
            check(runCatching{BuildPattern("Stack",1,1,if(reverse)pair.reversed() else pair)}.isFailure)
        }
        rejectInvalid()
    }

    private fun rejectInvalid() {
        val cells=mutableListOf(Cell(0,0,3),Cell(0,0,6))
        val example=BuildPattern("A",1,1,cells)
        cells.clear()
        val golden="VBP1/1/1/QQ/8/007024e9"
        check(example.share()==golden && BuildPattern.parse(golden)?.cells==example.cells)
        check(BuildPattern.parse(golden.replace("/8/","/7/"))==null)
        check(BuildPattern.parse(golden+"\n")==null && BuildPattern.parse("x".repeat(769))==null)
        // Even recomputing the checksum must not permit hidden data, a bad
        // Unicode name, an alternate number encoding or an invalid rectangle.
        for(body in listOf("VBP1/1/1/QQ/p","VBP2/1/1/QQ/P","VBP3/1/1/QQ/p",
            "VBP2/1/1/QQ/8","VBP1/1/1/QQ/8/item","VBP1/1/1/QQ/0",
            "VBP1/1/1/QQ/:","VBP1/1/1/QQ/88","VBP1/1/1/QR/8","VBP1/1/1/QQ==/8",
            "VBP1/1/1/_w/8","VBP1/1/1/AA/8","VBP1/1/1/IA/8","VBP1/1/1/**/8",
            "VBP1/01/1/QQ/8","VBP1/1/+1/QQ/8","VBP1/1/0/QQ/8","VBP1/4294967297/1/QQ/8",
            "VBP1/26/1/QQ/"+"8".repeat(26),"VBP1/1/22/QQ/"+"8".repeat(22))) {
            val crc=CRC32().apply { update(body.toByteArray()) }.value.toString(16).padStart(8,'0')
            check(BuildPattern.parse("$body/$crc")==null)
        }
        for(label in listOf(""," ","🪶".repeat(33),"A\u0000B","A\u202eB","\u200d","\ud800")) {
            check(example.renamed(label)==null)
        }
        check(BuildPattern.capture("A",Int.MAX_VALUE,1) { _,_ -> error("Oversize read") }==null)
        for(word in intArrayOf(0,5,7,262,512,-1,Int.MAX_VALUE)) {
            check(BuildPattern.capture("A",1,1){_,_-> word }==null)
        }
        for(extra in listOf(Cell(-1,0,4),Cell(0,1,1),Cell(0,0,0),Cell(0,0,5),Cell(0,0,7),
            Cell(0,0,3),Cell(0,0,2),Cell(0,0,6))) {
            check(runCatching { BuildPattern("A",2,1,example.cells+extra) }.exceptionOrNull() is IllegalArgumentException)
        }
    }
}
