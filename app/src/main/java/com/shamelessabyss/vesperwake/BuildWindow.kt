// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** ARC1 is one consistent window of the current world. Geometry is only a
 * preview. Rust rechecks the edit envelope and pays per accepted cell. */
internal class BuildWindow private constructor(val revision:Int,val left:Int,val top:Int,
    val stock:IntArray,private val data:IntArray,val room:IntArray?) {
    companion object {
        const val PAGE=112
        const val EDIT=278
        const val W=25
        const val H=21
        const val TAG=0x41524331
        fun read(get:(Int)->IntArray?):BuildWindow? {
            val head=get(PAGE)?.takeIf { it.size==28 && it[0]==TAG && it[3]==EDIT } ?: return null
            val cells=IntArray(W*H)
            for(row in 0 until H){
                val a=get(192+row) ?: return null
                if(a.size!=28 || a[0]!=TAG || a[1]!=head[1] || a[2]!=row)return null
                a.copyInto(cells,row*W,3,28)
            }
            return BuildWindow(head[1],head[10],head[11],IntArray(7){if(it==0)0 else head[it+3]},
                cells,get(111)?.takeIf { it.size==28 && it[0]==0x524f4d31 })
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
    fun index(x:Int,y:Int)=if(x-left in 0 until W && y-top in 0 until H)(y-top)*W+x-left else -1
    fun terrain()=IntArray(data.size){data[it] and 511}
    fun capture(x:Int,y:Int):Int {
        val word=data.getOrNull(index(x,y)) ?: return -1
        return if(word and 512!=0)word and 511 else word and 256
    }
    fun status(i:Int,op:Int):Int {
        val shift=when(op){in 1..4->10+3*(op-1);in 6..8->22+3*(op-6);else->return 1}
        return ((data.getOrNull(i) ?: return 2) ushr shift) and 7
    }
    fun existing(index:Int,op:Int):Int {
        val word=data.getOrNull(index) ?: return -1
        return if(op==6){if(word and 256!=0)6 else 0}else word and 255
    }
    class Stage(val words:IntArray,val ghost:IntArray,val feedback:IntArray,val counts:IntArray,
        val remaining:IntArray,val matched:Int,val blocked:Int,val short:Int,val distant:Int,val firstError:Int)
    fun preview(edits:List<Int>):Stage {
        val counts=IntArray(7);val remaining=IntArray(7)
        val flags=IntArray(data.size);val ghost=IntArray(data.size);val valid=ArrayList<Int>()
        var matched=0;var blocked=0;var short=0;var distant=0;var error=0
        for(word in edits.distinct()){
            val op=word ushr 10;val i=word and 1023
            if(i !in data.indices || op !in 1..8 || op==5)continue
            if(op<=6 && existing(i,op)==op){matched++;continue}
            if(op<=6)remaining[op]++
            ghost[i]=when(op){
                7,8->7
                6->256 or ghost[i]
                else->op or (ghost[i] and 256)
            }
            val verdict=if(op<=6 && counts[op]>=stock[op] && status(i,op)==0)3 else status(i,op)
            if(verdict!=0 && error==0)error=verdict
            val state=when(verdict){
                0->{valid.add(word);if(op<=6)counts[op]++;1}
                2->{distant++;4}
                3->{short++;3}
                else->{blocked++;2}
            }
            flags[i]=maxOf(flags[i],state)
        }
        return Stage(valid.toIntArray(),ghost,flags,counts,remaining,matched,blocked,short,distant,error)
    }
    fun plan(pattern:BuildPattern,x:Int,y:Int):List<Int>{
        val cells=pattern.cells
        if(index(x,y)<0 || index(x+pattern.width-1,y+pattern.height-1)<0)return emptyList()
        // Paid panels precede foreground on the same cell.
        return cells.sortedBy { if(it.tile==6)0 else 1 }.map { (it.tile shl 10) or index(x+it.x,y+it.y) }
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
