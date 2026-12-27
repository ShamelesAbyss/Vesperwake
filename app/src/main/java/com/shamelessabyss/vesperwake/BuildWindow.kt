// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** ARC1 is one consistent window of the current world. Geometry is only a
 * preview. Rust rechecks the edit envelope and pays per accepted cell. */
internal class BuildWindow private constructor(val revision:Int,val left:Int,val top:Int,
    val stock:IntArray,private val data:IntArray,val room:IntArray?,private val spans:ByteArray?,
    private val footings:IntArray?,val gatehouses:List<Gatehouse>,
    private val cairn:NightStores.ClaimedCairn?) {
    fun unstable(slot:Int)=footings?.getOrNull(slot)==24
    fun footing(slot:Int):Int?=footings?.getOrNull(slot)?.takeIf { it in 8..15 }?.and(7)
    val platforms:Boolean get()=spans!=null
    companion object {
        const val PAGE=112
        const val EDIT=278
        const val W=25
        const val H=21
        const val TAG=0x41524331
        const val SPAN=0x5350414e
        const val PLATFORM=BuildPattern.PLATFORM
        const val RECLAIM=10
        const val DECK_MARK=1024 // cutaway bit, distinct from ARC1's edit marker
        fun read(get:(Int)->IntArray?)=read(emptyList(),get)
        fun read(rooms:List<Gatehouse>,get:(Int)->IntArray?)=read(rooms,null,get)
        fun read(rooms:List<Gatehouse>,cairn:NightStores.ClaimedCairn?,get:(Int)->IntArray?):BuildWindow? {
            val head=get(PAGE)?.takeIf { it.size==28 && it[0]==TAG && it[3]==EDIT } ?: return null
            val cells=IntArray(W*H)
            for(row in 0 until H){
                val a=get(192+row) ?: return null
                if(a.size!=28 || a[0]!=TAG || a[1]!=head[1] || a[2]!=row)return null
                a.copyInto(cells,row*W,3,28)
            }
            val spans=if(head[12]!=SPAN)null else ByteArray(cells.size).also { marks ->
                // A torn extension invalidates the whole quote. Never
                // reinterpret an unread board as an empty space.
                for(part in 0..2){
                    val p=get(114+part) ?: return null
                    if(p.size!=28 || p[0]!=SPAN || p[1]!=head[1] || p[2]!=part)return null
                    for(n in 0 until 200){
                        val i=part*200+n
                        val v=(p[3+n/8] ushr (n%8*4)) and 15
                        if(i>=marks.size){if(v!=0)return null}
                        else {
                            if(v and 7==7)return null
                            marks[i]=v.toByte()
                        }
                    }
                }
            }
            return BuildWindow(head[1],head[10],head[11],IntArray(7){if(it==0)0 else head[it+3]},
                cells,get(111)?.takeIf { it.size==28 && it[0]==0x524f4d31 },spans,
                if(head[13]==0x46495431)head.copyOfRange(14,23) else null,rooms,cairn)
        }
        /** Geometry only. A bridge keeps the starting level. Stairs use
         * each endpoint and never put two steps in the same column. */
        fun spanPath(start:Int,end:Int,stairs:Boolean):List<Int>{
            if(start !in 0 until W*H || end !in 0 until W*H)return emptyList()
            val dx=end%W-start%W
            val dy=if(stairs)end/W-start/W else 0
            // Split extra treads from the foot of the stairs. Reversing
            // the stroke visits the same cells in the opposite order.
            if(dy>0)return spanPath(end,start,true).asReversed()
            val run=kotlin.math.abs(dx)
            val rise=kotlin.math.abs(dy)
            if(rise>run)return emptyList()
            return List(run+1){n->
                val level=n*(rise+1)/(run+1)
                start+n*dx.compareTo(0)+level*dy.compareTo(0)*W
            }
        }
        fun outline(start:Int,end:Int,shape:Int):List<Int> {
            if(start !in 0 until W*H || end !in 0 until W*H)return emptyList()
            val x=start%W;val y=start/W
            val u=end%W;val v=end/W
            if(shape==1)return if(kotlin.math.abs(x-u)>=kotlin.math.abs(y-v))
                (minOf(x,u)..maxOf(x,u)).map{y*W+it}
                else (minOf(y,v)..maxOf(y,v)).map{it*W+x}
            val out=ArrayList<Int>()
            for(j in minOf(y,v)..maxOf(y,v))for(i in minOf(x,u)..maxOf(x,u))
                if(shape==3 || i==x || i==u || j==y || j==v)out.add(j*W+i)
            return out
        }
    }
    /** A return to the original mouth, in batches within ordinary reach.
     * Only offer the contiguous part the Rust ARC1 survey can actually fit.
     * Empty stock still allows a quote. Set never spends a second time. */
    class Ascent(val x:Int,val bottom:Int,val heightLeft:Int,val drawing:BuildPattern)
    fun shaftSteps():Ascent? {
        val claim=cairn ?: return null
        val x=left+W/2
        val floor=top+1+H/2
        val rise=floor-claim.mouth.y
        if(!platforms || x!=claim.mouth.x || rise !in 1..claim.depth+1)return null
        val rows=ArrayList<Int>(3)
        for(level in 1..3) {
            val delta=minOf(level*2,rise)
            val row=floor-delta
            val i=index(x,row)
            // Existing boards bridge this part of the climb. A solid
            // face, wall, fluid or reservation must end the current run.
            if(existing(i,PLATFORM)!=PLATFORM) {
                val check=status(i,PLATFORM)
                if(check!=0 && check!=3)break
                rows.add(row)
            }
            if(delta==rise)break
        }
        if(rows.isEmpty())return null
        val highest=rows.last()
        val parts=rows.map { BuildPattern.Cell(0,it-highest,PLATFORM) }
        return Ascent(x,rows.first(),rise,BuildPattern("Shaft steps",1,rows.first()-highest+1,parts))
    }

    fun index(x:Int,y:Int)=if(x-left in 0 until W && y-top in 0 until H)(y-top)*W+x-left else -1
    private fun deck(i:Int)=(spans?.get(i)?.toInt() ?: 0) and 8!=0
    fun terrain()=IntArray(data.size){(data[it] and 511) or if(deck(it))DECK_MARK else 0}
    fun capture(x:Int,y:Int):Int {
        val i=index(x,y)
        val word=data.getOrNull(i) ?: return -1
        // A pre-existing buried or panelled board can stay in the world,
        // but the builder cannot reproduce that stack as a new placement.
        if(deck(i))return if(word and 511==0)PLATFORM else -1
        return if(word and 512!=0)word and 511 else word and 256
    }
    fun status(i:Int,op:Int):Int {
        if(op==PLATFORM || op==RECLAIM){
            val pages=spans ?: return 1
            if(i !in data.indices)return 2
            if(deck(i)!=(op==RECLAIM))return 4
            return pages[i].toInt() and 7
        }
        val shift=when(op){in 1..4->10+3*(op-1);in 6..8->22+3*(op-6);else->return 1}
        return ((data.getOrNull(i) ?: return 2) ushr shift) and 7
    }
    fun existing(index:Int,op:Int):Int {
        val word=data.getOrNull(index) ?: return -1
        if(op==PLATFORM && word and 255==0){
            if(deck(index))return PLATFORM
            if(word and 256!=0)return 6
        }
        return if(op==6){if(word and 256!=0)6 else 0}else word and 255
    }
    class Stage(val words:IntArray,val ghost:IntArray,val feedback:IntArray,val counts:IntArray,
        val remaining:IntArray,val matched:Int,val blocked:Int,val short:Int,val distant:Int,val firstError:Int)
    fun preview(edits:List<Int>):Stage {
        val counts=IntArray(7);val remaining=IntArray(7)
        val flags=IntArray(data.size);val ghost=IntArray(data.size);val valid=ArrayList<Int>()
        var matched=0;var blocked=0;var short=0;var distant=0;var error=0
        var returned=0
        for(word in edits.distinct()){
            val op=word ushr 10;val i=word and 1023
            if(i !in data.indices || op !in 1..RECLAIM || op==5)continue
            val paid=op<=6 || op==PLATFORM
            val id=BuildPattern.stockId(op)
            val timberReturn=op==7 || op==RECLAIM
            if(paid && existing(i,op)==op){matched++;continue}
            if(paid)remaining[id]++
            ghost[i]=when(op){
                7,8->7
                PLATFORM->DECK_MARK
                RECLAIM->RECLAIM
                6->256 or ghost[i]
                else->op or (ghost[i] and 256)
            }
            val check=status(i,op)
            val verdict=when{
                check!=0->check
                paid && counts[id]>=stock[id]->3
                timberReturn && returned>=999-stock[6]->6
                else->0
            }
            val state=when(verdict){
                0->{valid.add(word);if(paid)counts[id]++;if(timberReturn)returned++;1}
                2->{distant++;4}
                3->{short++;3}
                else->{if(error==0)error=verdict;blocked++;2}
            }
            flags[i]=maxOf(flags[i],state)
        }
        return Stage(valid.toIntArray(),ghost,flags,counts,remaining,matched,blocked,short,distant,error)
    }
    fun plan(pattern:BuildPattern,x:Int,y:Int):List<Int>{
        val cells=pattern.cells
        if(pattern.hasPlatforms && !platforms)return emptyList()
        if(index(x,y)<0 || index(x+pattern.width-1,y+pattern.height-1)<0)return emptyList()
        // Paid panels precede foreground on the same cell.
        return cells.sortedBy { if(it.tile==6)0 else 1 }.map { (it.tile shl 10) or index(x+it.x,y+it.y) }
    }
    /** The player's whole drawn span, including unbought and distant
     * boards. Saving a sketch copies no terrain and cannot issue a verb. */
    fun boardPlan(edits:List<Int>,stairs:Boolean):BuildPattern? {
        if(!platforms || edits.isEmpty() || edits.size>data.size)return null
        val cells=edits.map { word->
            val i=word and 1023
            if(word ushr 10!=PLATFORM || i !in data.indices)return null
            i
        }.distinct()
        val x=cells.minOf { it%W }
        val y=cells.minOf { it/W }
        return BuildPattern(if(stairs)"My stair" else "My span",
            cells.maxOf { it%W }-x+1,cells.maxOf { it/W }-y+1,
            cells.map{BuildPattern.Cell(it%W-x,it/W-y,PLATFORM)})
    }
    fun inspection():String {
        val p=room ?: return "Step inside a room on solid ground to inspect it."
        if(p[1]==2)return "House plan · active cabin. Check the residents in Market."
        if(p[1]==1)return "Shelter ready · "+listOf("Wick","Ivy","Bran").filterIndexed{i,_->p[3] and (1 shl i)!=0}.joinToString(" · ")+
            "\n${p[6]} standing bays · ${p[4]} fittings · ${p[8]} doors · ${p[9]} lights"
        return listOf("Stand inside on solid ground.","Seal gaps in the walls and roof.",
            "Fit a low timber panel in each standing bay.","Leave a two-high doorway under a lintel. Panel only the top half.",
            "Set Lumen inside, clear of the doorway.","Add an upper panel over a backed bay to fit it out.",
            "Clear fluids, moving soil or the hunt.","Allow three clear standing bays.","Separate large spaces with doorways.")
            .filterIndexed { i,_-> p[2] and (1 shl i)!=0 }.joinToString("\n")
    }
}
