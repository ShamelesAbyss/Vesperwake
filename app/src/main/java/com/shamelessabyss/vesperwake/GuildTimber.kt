// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Carved backing on a paid GAT1 room. The skyline and keeper lamp
 * belong to GatehousePaint. The mounted roof stays in the Hearth pass. */
internal object GuildTimber {
    // Six panels and their seams, four end posts, three lintels and a window.
    const val LIMIT=38
    private const val INK=0xff21192e.toInt()
    private const val OAK=0xff663341.toInt()
    private const val RUST=0xffa45238.toInt()
    private const val GOLD=0xffffb05d.toInt()
    private const val IVORY=0xffffebad.toInt()
    private const val JADE=0xff83f4cc.toInt()
    private const val TEAL=0xff286171.toInt()
    private const val CORAL=0xffe06a50.toInt()
    private const val SLATE=0xff4a3b59.toInt()
    private const val ASH=0xffb09499.toInt()

    fun bay(rooms:List<Gatehouse>,col:Int,row:Int):Int {
        for(i in rooms.indices) {
            val room=rooms[i]
            if(room.stage==2 && room.service in 2..4 && room.fitted==511 && room.faults==0 &&
                col-room.center in -1..1 && row-room.floor in -2..-1)return i
        }
        return -1
    }

    /** Called only at the upper west panel in the column-major soil pass.
     * Let the regular connected-board painter handle extensions, missing
     * panels, stale roof tiles, flooded interiors and partial views. */
    fun draw(b:LumenQuadBatch,kind:Int,faces:IntArray,c:Int,r:Int,tiles:IntArray,field:ByteArray,
             cols:Int,rows:Int,tx:Int,ty:Int,x:Float,y:Float,u:Float):Boolean {
        if(!b.artReady || !b.canFitScene(LIMIT) || u !in 10f..4096f || kind !in 0..2 ||
            c !in 1..12 || r !in 1..26 || tx !in 0 until cols-2 || ty !in 1 until rows-1 ||
            field.size!=2*cols*rows)return false
        fun plank(col:Int,row:Int)=
            (faces[col*7+row/4] ushr (8*(row%4))) and 255 in 18..22
        for(i in 0..2) {
            val at=ty*cols+tx+i
            if(tiles[at-cols]!=3 || field[at-cols].toInt()!=3 || plank(c+i,r-1))return false
            for(j in 0..1) {
                val index=at+j*cols
                if(!plank(c+i,r+j) || tiles[index]!=0 || field[index].toInt()!=0)return false
            }
        }
        for(j in 0..1)if(plank(c-1,r+j) || plank(c+3,r+j))return false

        val p=u/16f
        fun cut(a:Int,t:Int,w:Int,h:Int,hi:Int,lo:Int=hi) {
            b.gradient(x+a*p,y+t*p,x+(a+w)*p,y+(t+h)*p,hi,lo)
        }
        // Shared horizontal runs replace the three sets of nested seams.
        // All shadow and glass stay inside the 48 by 32 pixel wall.
        val trim=when(kind){0->ASH;1->TEAL;else->CORAL}
        val light=when(kind){0->GOLD;1->JADE;else->IVORY}
        cut(0,0,48,32,if(kind==1)0xff665058.toInt() else 0xff8f4638.toInt(),0xff492633.toInt())
        for(j in 1..6)cut(0,32*j/6-1,48,1,0xff3a2031.toInt())
        cut(0,0,48,3,trim,INK)
        cut(0,1,48,1,light)
        for(i in 0..1) {
            val l=42*i
            cut(l,2,6,30,INK)
            cut(l+1,2,4,29,trim,if(kind==1)INK else OAK)
            cut(l,4,6,2,light,trim)
            cut(l+1,26,4,3,trim,INK)
        }
        when(kind) {
            0 -> {
                // Masons. Stepped stone arch over a split lancet.
                for(i in 0..1) {
                    val l=7+28*i
                    cut(l,7,6,18,SLATE,INK)
                    cut(l+1,8,4,14,ASH,SLATE)
                    cut(l-1,22,8,4,ASH,SLATE)
                    cut(l+2,11,2,5,GOLD,RUST)
                }
                cut(15,8,18,13,INK)
                cut(18,5,12,4,SLATE,INK)
                cut(21,3,6,4,ASH,SLATE)
                cut(17,9,14,10,GOLD,IVORY)
                cut(19,7,10,2,RUST,GOLD)
                cut(22,5,4,2,IVORY,GOLD)
                cut(23,7,2,12,INK)
                cut(17,12,14,1,OAK)
                cut(13,19,22,3,ASH,SLATE)
                cut(15,19,18,1,GOLD)
                cut(20,22,8,3,SLATE,INK)
                cut(23,22,2,2,GOLD)
                cut(5,29,38,3,SLATE,INK)
            }
            1 -> {
                // Tidemenders. Louvered shutters and a bronze porthole.
                for(i in 0..1) {
                    val l=7+27*i
                    cut(l,8,7,15,INK)
                    for(j in 0..2)cut(l,8+4*j,7,4,if(j==0)JADE else 0xff59b0ac.toInt(),TEAL)
                }
                cut(14,8,20,10,INK)
                cut(16,6,16,14,INK)
                cut(19,4,10,18,INK)
                cut(15,9,18,8,GOLD,RUST)
                cut(17,7,14,12,GOLD,RUST)
                cut(20,5,8,16,IVORY,RUST)
                cut(17,10,14,6,JADE,IVORY)
                cut(18,9,12,8,JADE,IVORY)
                cut(20,7,8,12,TEAL,IVORY)
                cut(17,12,14,1,TEAL)
                cut(23,7,2,12,TEAL)
                cut(20,9,2,2,IVORY)
                cut(22,8,1,1,IVORY)
            }
            else -> {
                // Fletchers. Tall paired slits framed by downturned vanes.
                for(i in 0..1) {
                    val l=13+13*i
                    cut(l,6,9,16,INK)
                    cut(l+2,4,5,3,INK)
                    cut(l+2,7,5,12,CORAL,IVORY)
                    cut(l+3,6,3,4,IVORY,GOLD)
                    cut(l+1,12,7,1,INK)
                    cut(l,19,9,2,CORAL,RUST)
                    for(j in 0..2)cut(if(i==0)6+2*j else 39-2*j,7+3*j,3,6,
                        if(j==0)GOLD else CORAL,OAK)
                }
                cut(23,3,2,20,GOLD,RUST)
                cut(21,4,6,2,IVORY,GOLD)
                cut(20,22,8,2,CORAL,OAK)
            }
        }
        return true
    }
}
