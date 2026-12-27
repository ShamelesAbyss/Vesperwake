// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** Camp receives four Rust offers. The host must neither infer a missing
 * span from the wood count nor shift its support plane when the map pans. */
internal object SpanChecks {
    private const val X=-2051
    private const val FLOOR=43
    private const val ROW=FLOOR-2
    private const val MX=296f
    private const val MY=184f

    private fun camp(verb:Int,slot:Int=0,geo:IntArray=IntArray(112))=RootsPanel(6,
        IntArray(28).apply {
            this[0]=RootsPanel.QUERY
            this[1]=197
            this[3+slot]=verb
            this[7]=100
            this[8]=9
            this[13]=1
            this[15]=X
            this[16]=FLOOR
        },IntArray(0),geo)

    private fun cards() {
        val font=LumenUiAtlas.bake()
        val b=LumenQuadBatch(320,320)
        val dig=RootsPanel(2,camp(0).p,IntArray(0),IntArray(0))
        check(dig.extraSide(.625f,2)==16 && dig.enabled(16) && dig.label(12)=="Camp")
        val trail=IntArray(28).apply { this[27]=0x54524c31 }
        for(slot in 0..3) for(verb in listOf(0,265,266)) {
            val panel=camp(verb,slot)
            val page=panel.p.copyOf()
            val road=WaterRoad(trail,31L,IntArray(28),panel)
            val side=panel.extraSide((slot+.5f)/4f,1)
            val label=when(verb) { 265->"Span 3W"; 266->"Lift +3W"; else->"" }
            check(side==slot+6 && road.permits(side)==(verb!=0))
            check(road.roots?.verb(side)==verb && panel.label(side)==label)
            check((6..9).filter(road::permits)==if(verb==0) emptyList<Int>() else listOf(side))
            check(("Three wood" in panel.status)==(verb==265))
            check(("Push down to drop" in panel.status)==(verb==266))
            val duel=WaterRoad(trail,31L,IntArray(28).apply { this[14]=1 },panel)
            check(!duel.permits(side) && duel.scenery===panel)
            for(width in listOf(288f,432f)) {
                b.clear()
                panel.bar(b,font,0f,0f,width,48f)
                check(b.dropped==0)
                // Decode the actual label quads, excluding the emblem and inlay.
                val text=label.filter { it!=' ' }
                val f=b.floats
                var index=0
                for(q in 0 until b.count) {
                    val i=q*16
                    if(b.flags[q] and 255!=LumenQuadBatch.TEX_UI ||
                        f[i+1] !in 48f..<96f || f[i+5]>=114/256f) continue
                    check(f[i]>=slot*width/4 && f[i+2]<=(slot+1)*width/4)
                    val g=font.glyph(text[index++])
                    check(f[i+4]==g.u0 && f[i+5]==g.v0 && f[i+6]==g.u1 && f[i+7]==g.v1)
                }
                check(index==text.length)
            }
            check(panel.p.contentEquals(page))
        }
    }

    private fun near(value:Float,expected:Float)=check(abs(value-expected)<.002f) { "$value / $expected" }

    private fun deckWindow() {
        val cache=DeckWindow()
        val key=IntArray(28)
        val scratch=IntArray(28)
        var bits=-1
        var calls=0
        var failure=0
        fun read(dx:Double=.72,dy:Double=.01,left:Int=X-32,cols:Int=64,sid:Long=8L,
                 active:Boolean=true,playing:Boolean=true)=
            cache.sample(sid,X+dx,ROW+dy,left,cols,key,scratch,active,playing) { page ->
                calls++
                check(page in 117..118)
                scratch.fill(0)
                scratch[0]=bits
                scratch[27]=bits
                page!=failure
            }
        check(read(active=false)==null && read(playing=false)==null)
        check(read(left=X-8,cols=16)==null && calls==0)
        val both=checkNotNull(read())
        val wings=(0xffffL shl 24).inv()
        check(calls==2 && both[0]==wings && both[27]==wings)
        check(both.sliceArray(1..26).all{it==0L})
        check(read(dx=.07,dy=.98)===both && read(playing=false)===both && calls==2)
        check(read(left=X-32,cols=29)===both && calls==2)
        key[2]++
        check(read(playing=false)==null && calls==2)
        check(read()===both && calls==4)
        check(read(dx=1.01)===both && read(dy=-.01)===both && calls==8)
        bits=0
        failure=118
        check(read(sid=7L)==null && calls==10 && both[0]==wings)
        failure=0
        check(read(sid=7L)==null && calls==12 && read(sid=7L)==null && calls==12)
        key[3]++
        bits=Int.MIN_VALUE
        val right=checkNotNull(read(left=X,cols=32))
        check(calls==13 && right[0]==Long.MIN_VALUE)
        bits=1
        val left=checkNotNull(read(left=X-32,cols=32))
        check(calls==14 && left[27]==Long.MIN_VALUE+1L && right[0]==Long.MIN_VALUE)
        check(read()===left && calls==14)
    }

    private fun wider() {
        val batch=LumenQuadBatch(LumenQuadBatch.FIELD_FRONT,LumenQuadBatch.HUD_RESERVE)
        val centre=IntArray(112)
        val wings=LongArray(28)
        val tiles=IntArray(64*28)
        val panel=RootsPanel(1,camp(0).p,IntArray(0),centre,deckRows=wings)
        val u=31.375f
        val cy=ROW+.1234
        val mx=1163.25f
        fun draw(cx:Double=X+.2,b:LumenQuadBatch=batch) {
            b.clear()
            if(b===batch)b.holdForLater(LumenQuadBatch.ENCOUNTER_RESERVE)
            panel.soil(b,mx,MY,cx,cy,u,X+.1,ROW+.01,tiles,64,28,X-32,ROW-12,0L)
            check(b.dropped==0 && b.criticalDrops==0 && b.attempted==b.count)
        }
        // A free-standing end, both joins to the legacy window, opposite
        // endpoint at bit 63 and a buried board that cannot hold the player.
        for(i in intArrayOf(0,23,40,63))wings[12]=wings[12] or (1L shl i)
        centre[3]=23
        centre[15*7+3]=23
        for(x in listOf(X+.99,X-.123,X+.99)) {
            draw(x)
            check(batch.count==30)
            val f=batch.floats
            near(f[0],mx+(X-32-x).toFloat()*u)
            near(f[25*16+2],mx+(X+32-x).toFloat()*u)
            near(f[1],MY+(ROW-cy).toFloat()*u)
            for(at in intArrayOf(5,15))check(f[at*16+2]==f[(at+5)*16])
            check(f[5*16+2+16]==f[10*16+16])
            check(f[2*16+3]>f[3] && f[3*16]>f[2*16])
        }
        tiles[12*64+23]=3
        draw()
        check(batch.count==25)
        tiles[12*64+23]=0
        // Both 32-bit signs set. Max density is one continuous run per row,
        // worst fragmentation is alternating supports with a gap at each end.
        val outer=(0xffffL shl 24).inv()
        wings.fill(outer)
        centre.fill(0x17171717)
        draw()
        check(batch.count==56)
        val tight=LumenQuadBatch(28)
        draw(b=tight)
        check(tight.count==28)
        near(tight.floats[2]-tight.floats[0],64*u)
        for(i in tiles.indices)tiles[i]=i and 1
        draw()
        check(batch.count==896 && batch.canFitScene(640))
        for(i in 0 until batch.count)near(batch.floats[i*16+2]-batch.floats[i*16],u)
        // A reused encoder must not replay a removed lip or a covered mask.
        tiles.fill(1)
        draw()
        check(batch.count==0)
        tiles.fill(0)
        centre.fill(0)
        wings.fill(0L)
        draw()
        check(batch.count==0)
    }

    fun verify() {
        deckWindow()
        wider()
        cards()
        // Fractional negative x and a support row in all four byte lanes.
        // The geology sample follows the player, the raster has a different origin.
        val b=LumenQuadBatch(15)
        val px=X+.9375
        for(u in listOf(16f,32f,45.5f)) for(pan in listOf(0.0,1.375)) {
            val cx=X+.25+pan
            val cy=ROW+1.5-pan
            val top=MY+(ROW-cy).toFloat()*u
            val start=MX+(X-1-cx).toFloat()*u
            fun preview(verb:Int) {
                b.clear()
                camp(verb,3).hands(b,MX,MY,cx,cy,u,px,FLOOR-.72,87L)
                check(b.dropped==0 && b.count==if(verb==265)12 else 0)
            }
            preview(0)
            preview(266)
            preview(265)
            for(slot in 0..2) {
                val i=slot*4*16
                near(b.floats[i],start+slot*u)
                near(b.floats[i+1],top)
                near(b.floats[i+2],start+(slot+1)*u)
            }
            val cells=IntArray(9*8)
            for(lane in 0..3) {
                val geo=IntArray(112)
                for(col in 7..9) geo[col*7+2]=23 shl (lane*8)
                val panel=camp(266,geo=geo)
                val original=geo.copyOf()
                fun draw(source:RootsPanel=panel,left:Int=X-5) {
                    b.clear()
                    source.soil(b,MX,MY,cx,cy,u,px,ROW+4.28-lane,cells,9,8,left,ROW-3,121L)
                    check(b.dropped==0)
                }
                draw()
                check(b.count==15)
                for(q in 0 until b.count) {
                    val i=q*16
                    val f=b.floats
                    val x=start+q/5*u
                    check(b.flags[q]==LumenQuadBatch.TEX_SOLID)
                    check(f[i]>=x && f[i]<f[i+2] && f[i+2]<=x+u)
                    check(f[i+1]>=top && f[i+1]<f[i+3] && f[i+3]<=top+.34f*u)
                    if(q%5==1) {
                        near(f[i],x)
                        near(f[i+1],top)
                        near(f[i+2],x+u)
                        near(f[i+3],top+.063f*u)
                        near(f[i+8],1f)
                        near(f[i+9],207/255f)
                        near(f[i+10],129/255f)
                    }
                }
                for(tile in 1..5) {
                    cells[3*9+5]=tile
                    draw()
                    check(b.count==10 && cells[3*9+5]==tile)
                    near(b.floats[0],start)
                    near(b.floats[80],start+2*u)
                }
                cells[3*9+5]=0
                draw(left=X+1)
                check(b.count==5)
                near(b.floats[0],start+2*u)
                draw(camp(0))
                check(b.count==0)
                draw(camp(266,geo=geo.copyOf(111)))
                check(b.count==0 && geo.contentEquals(original))
            }
        }
        println("SPAN_PASS Camp card UVs and verbs, three-tile preview, signed 64-wide support plane, four lanes, pan, solids, cache and pressure")
    }
}
