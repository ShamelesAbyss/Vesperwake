// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.*
import kotlin.math.floor
import kotlin.math.roundToInt

internal object BlightChecks {
    private fun artwork() {
        val a=BlightSheet
        val pixels=a.pixels
        check(PrismaAtlas.SURVEYOR_WIDTH==324 && PrismaAtlas.SURVEYOR_HEIGHT==156)
        check(pixels.size==BlightSheet.WIDTH*BlightSheet.HEIGHT)
        val occupied=BooleanArray(pixels.size)
        val hashes=mutableSetOf<Int>()
        for(kind in 1..2) for(ripe in listOf(false,true)) for(beat in 0..1) {
            val left=a.left(ripe,beat)
            val top=a.top(kind)
            var n=0
            var hash=19
            for(y in top-1..top+22) for(x in left-1..left+24) {
                check(x in 216..323 && y in 104..155)
                val i=(y-104)*108+(x-216)
                val c=pixels[i]
                if(x !in left..left+23 || y !in top..top+21) {
                    check(c==0)
                    continue
                }
                check(!occupied[i])
                occupied[i]=true
                if(c!=0) {
                    n++
                    check(c ushr 24==255)
                }
                hash=hash*31+c
            }
            check(n in 70..400 && hashes.add(hash))
        }
        check(pixels.indices.all { occupied[it] || pixels[it]==0 })
        for(i in 0 until PrismaAtlas.SURVEYOR_COUNT) {
            val r=PrismaAtlas.surveyor(i)
            check(r.top+r.height+2<=104 || r.left+r.width+2<=216)
        }
    }

    private fun shuttleChoice() {
        check(BlightFlora.shuttle(null)==-1 && BlightFlora.shuttle(IntArray(4))==-1)
        for(n in 1..8) for(age in 0..1) for(mask in 0 until (1 shl n)) {
            val page=IntArray(28)
            page[0]=0x43524231;page[1]=1;page[2]=age;page[3]=n
            for(i in 0 until n) {
                page[4+i*3]=i-5
                page[5+i*3]=-15
                page[6+i*3]=if(mask and (1 shl i)!=0)15 else 14
            }
            val original=page.copyOf()
            check(BlightFlora.shuttle(page)==if(mask==0)-1 else mask.countTrailingZeroBits())
            check(page.contentEquals(original))
            page[1]=2
            check(BlightFlora.shuttle(page)==-1)
        }
        // A bad entry after an otherwise eligible orchid invalidates the choice too.
        val pair=IntArray(28).apply { intArrayOf(0x43524231,1,0,2,-3,42,15,2,42,15).copyInto(this) }
        check(BlightFlora.shuttle(pair)==0)
        for((index,value) in listOf(0 to 0,1 to 3,2 to -1,3 to 9,4 to Int.MAX_VALUE,5 to Int.MIN_VALUE,
            7 to -4,7 to -3,8 to 43,9 to 16,9 to 0,10 to 1,27 to 1)) {
            check(BlightFlora.shuttle(pair.copyOf().apply { this[index]=value })==-1)
        }
    }

    private fun pipChoice() {
        check(BlightFlora.pip(null)==-1 && BlightFlora.pip(IntArray(3))==-1)
        // Exhaust every short row of unripe, ripe and full-strength vines,
        // including the case where only the east end can host Pip.
        var rows=1
        for(n in 1..8) {
            rows*=3
            for(age in 0..1)for(code in 0 until rows) {
                val page=IntArray(28)
                page[0]=0x43524231;page[1]=2;page[2]=age;page[3]=n
                var bits=code
                var first=-1
                for(i in 0 until n) {
                    val k=4+i*3
                    page[k]=i-5
                    page[k+1]=-15
                    page[k+2]=when(bits%3){0->7;1->8;else->15}
                    bits/=3
                    if(i==0 || first>=0 || minOf(page[k-1],page[k+2])<8)continue
                    if(page[k-1]==15)first=i-1 else if(page[k+2]==15)first=i
                }
                val before=page.copyOf()
                check(BlightFlora.pip(page)==first && page.contentEquals(before))
            }
        }
        val bed=IntArray(28).apply {
            intArrayOf(0x43524231,2,1,4,-8,42,15,-6,42,8,-5,42,15,-4,42,15).copyInto(this)
        }
        check(BlightFlora.pip(bed)==2)
        check(BlightFlora.pip(bed.copyOf().apply { this[3]=2;fill(0,10) })==-1)
        // An eligible pair cannot salvage a stale tail or a malformed late entry.
        for((i,v) in listOf(0 to 0,1 to 1,1 to 3,2 to 2,3 to 0,3 to 3,3 to 9,4 to Int.MIN_VALUE,
            5 to Int.MAX_VALUE,13 to -5,13 to -11,14 to 41,15 to 16,15 to 0,16 to 1,27 to 1)) {
            check(BlightFlora.pip(bed.copyOf().apply { this[i]=v })==-1)
        }
    }

    fun verify() {
        artwork()
        shuttleChoice()
        pipChoice()
        val world=(0L..256L).asSequence().map { Sandbox.begin(it) }.first { g ->
            val a=floor(g.x).toInt()
            (-5..5).all { g.groundElevation(a+it)==g.groundElevation(a) }
        }
        val x=floor(world.x).toInt()
        val y=world.groundElevation(x)
        val cols=17
        val rows=13
        val left=x-8
        val top=y-7
        val at=7*cols+8
        val tiles=IntArray(cols*rows)
        val geo=ByteArray(tiles.size*2)
        val surface=checkNotNull(StrataWindow().sample(world,left,cols))
        val light=CaveLight.sample(world,left,top,cols,rows,true)
        val full=CaveLight.sample(world,left,top,cols,rows,true,listOf(WispEmitter(x+1,y-1)))
        val panel=RootsPanel(0,IntArray(28),IntArray(0),IntArray(112))
        fun set(i:Int,material:Int) {
            tiles[i]=material and 7
            geo[i]=material.toByte()
        }
        val page=IntArray(28).apply {
            this[0]=0x43524231;this[1]=1;this[3]=1;this[4]=x;this[5]=y;this[6]=8
        }
        fun paint(p:IntArray?=page,tick:Long=0L,l:LightField=light,translated:Float=0f,
                  b:LumenQuadBatch=LumenQuadBatch(1536,320),u:Float=32f,ox:Float=translated,wild:IntArray?=null):LumenQuadBatch {
            panel.soil(b,8.5f*u,6.5f*u,x+.5,y-.5,u,x+.5,y-.75,tiles,cols,rows,left,top,tick,geo)
            b.waylights.blight(p,wild)
            b.waylights.draw(b,tiles,cols,left,top,l,surface,ox,translated,u,640,480)
            check(b.count<=Waylights.LIMIT && b.dropped==0)
            return b
        }
        val wax=IntArray(28).apply { this[0]=0x574c4431;this[16]=98;this[24]=3 }
        check(BlightFlora.wax(wax) && !BlightFlora.wax(null) && !BlightFlora.wax(IntArray(8)))
        check(BlightFlora.wax(wax.copyOf().apply { this[11]=8; this[26]=85 }))
        for((i,v) in listOf(0 to 0,12 to 180,14 to 1,16 to 97,16 to 0,24 to 1,26 to 90))
            check(!BlightFlora.wax(wax.copyOf().also { it[i]=v }))
        for(kind in 1..2) for(ascended in 0..1) for(strength in 1..15) {
            page[1]=kind
            page[2]=ascended
            page[6]=strength
            set(at,if(kind==1)35 else 25)
            val still=paint()
            val bonus=paint(wild=wax)
            check(bonus.count==still.count+(if(kind==2 && strength>=8)2 else 0))
            check(still.floats.copyOf(still.count*16).contentEquals(bonus.floats.copyOf(still.count*16)))
            val offset=paint(translated=3f)
            val guest=kind==1 && strength==15
            check(still.count==when {guest->29;strength>=8->5;else->3})
            if(guest) {
                val plain=paint(page.copyOf().also { it[6]=14 })
                check(plain.count==5 && plain.floats.copyOf(80).contentEquals(still.floats.copyOf(80)))
            }
            check(still.floats.contentEquals(paint().floats))
            check(!still.floats.contentEquals(paint(tick=32L).floats))
            check(still.flags[1]==LumenQuadBatch.TEX_SURVEYOR)
            val f=still.floats
            val u=(f[20]*TrailSheet.WIDTH).roundToInt()
            val v=(f[21]*TrailSheet.HEIGHT).roundToInt()
            check(u in if(strength>=8)listOf(271,298) else listOf(217,244))
            check(v==if(kind==1)106 else 132)
            check((f[22]*TrailSheet.WIDTH).roundToInt()==u+24 && (f[23]*TrailSheet.HEIGHT).roundToInt()==v+22)
            for(i in 0 until still.count) {
                check(still.flags[i] and LumenQuadBatch.FLAG_CRITICAL==0)
                val j=16*i
                check(f[j]>=256f && f[j+2]<=288f && f[j+1]>=192f && f[j+3]<=224f)
                for(z in j..j+3) check(kotlin.math.abs(f[z]+3f-offset.floats[z])<.001f)
            }
        }
        page[2]=0
        set(at,3)
        check(paint().count==0)
        page[2]=1
        check(paint().count==5)
        set(at,2)
        check(paint().count==5)
        page[1]=1
        check(paint().count==0)
        set(at,0)
        check(paint().count==0)
        set(at,3)
        set(at-cols,2)
        check(paint().count==0)
        set(at-cols,8)
        check(paint().count==0)
        set(at-cols,0)
        geo[at]=36 // concealed ore, rendered stone
        check(paint().count==0)
        set(at,3)
        check(paint(null).count==0 && paint(IntArray(4)).count==0)
        for((i,v) in listOf(0 to 0,1 to 0,1 to 3,2 to 2,3 to 0,3 to 9,4 to Int.MAX_VALUE,
            5 to Int.MIN_VALUE,6 to 0,6 to 16)) {
            check(paint(page.copyOf().also { it[i]=v }).count==0)
        }
        val blocked=page.copyOf().also { it[4]=x+2 }
        set(at+2,3)
        set(at+1-cols,2)
        check(full.at(x+2,y-1)>0 && paint(blocked,l=full).count==0)
        set(at+1-cols,0)
        blocked[4]=x+4
        set(at+4,3)
        check(light.at(x+4,y-1)==0 && paint(blocked).count==0)
        check(paint(blocked,l=full).count==29)
        blocked[6]=14
        check(paint(blocked,l=full).count==5)
        // The 24 solid quads sit in the same visible air cell. Neither
        // wing beats nor the stationary thread may hide the mote or glint.
        val frames=LumenQuadBatch(256,192)
        for(u in listOf(12f,16f,20f,24f,32f,44f,64f)) {
            val shapes=mutableSetOf<Int>()
            val still=paint(u=u).floats
            for(time in 0L..60L step 4) {
                frames.clear()
                val sample=paint(tick=time,u=u,b=frames)
                val f=sample.floats
                check(sample.count==29)
                // Both eyes and the bridge of each crescent survive even
                // the smallest zoom. Check the stationary silk too.
                for(i in listOf(11,20,23,27,28)) {
                    val k=i*16
                    check(f[k+2]-f[k]>=.999f && f[k+3]-f[k+1]>=.999f)
                }
                for(i in 5 until sample.count) {
                    val k=i*16
                    check(sample.flags[i]==LumenQuadBatch.TEX_SOLID && f[k]<f[k+2] && f[k+1]<f[k+3])
                    check(f[k]>=8*u && f[k+2]<=9*u && f[k+1]>=6*u && f[k+3]<=7*u)
                    for(j in 2..4) {
                        val g=j*16
                        check(f[k+2]<=f[g] || f[k]>=f[g+2] || f[k+3]<=f[g+1] || f[k+1]>=f[g+3])
                    }
                }
                shapes.add(f.copyOfRange(5*16,23*16).contentHashCode())
                for(k in 23*16 until 29*16)check(f[k]==still[k])
            }
            check(shapes.size==3)
        }
        val pair=page.copyOf().apply {
            this[3]=2; this[4]=x-1; this[7]=x+1; this[8]=y; this[9]=15
        }
        set(at-1,35);set(at+1,35)
        check(paint(pair).count==34)
        // West cell clipped or covered. East remains visible but unvisited.
        check(paint(pair,ox=-225f).count==5)
        set(at-1-cols,2)
        check(paint(pair).count==5)
        pair[6]=14
        check(BlightFlora.shuttle(pair)==1 && paint(pair).count==29)
        set(at-1-cols,0)
        set(at-1,0);set(at+1,0)
        val reuse=LumenQuadBatch(1536,320)
        reuse.waylights.stage(tiles,geo,cols,rows,left,top,x+.5,y-.75,0)
        reuse.waylights.blight(page)
        reuse.clear()
        check(paint(null,b=reuse).count==0)
        check(paint(b=LumenQuadBatch(256,193)).count==0)
        page[3]=8
        repeat(8) { i ->
            val dx=i-3
            page[4+i*3]=x+dx;page[5+i*3]=y;page[6+i*3]=8+i
            set(at+dx,35)
        }
        val vines=page.copyOf().apply { this[1]=2; this[27]=14 }
        repeat(8) { set(at+it-3,25) }
        val stars=paint(vines,l=full,wild=wax,b=LumenQuadBatch(256,192))
        check(stars.count==56 && stars.dropped==0)
        stars.clear()
        check(paint(vines,l=full,b=stars).count==40)
        // The original 8..15 row now hosts Pip in the last cell. Reserve
        // every gold and Wax star even under the minimum scene allowance.
        vines[27]=15
        for(garden in listOf(null,wax)) {
            stars.clear()
            check(paint(vines,l=full,wild=garden,b=stars).count==64)
            check((0 until 64).count { stars.flags[it]==LumenQuadBatch.TEX_SURVEYOR }==8)
            for(i in 40 until 64)check(stars.floats[i*16]>=384f && stars.floats[i*16+2]<=416f)
        }
        for(i in 0..7)vines[6+i*3]=15
        check(BlightFlora.pip(vines)==0)
        check(paint(vines,l=full,ox=-161f,wild=wax).count==49)
        set(at-2-cols,2)
        check(paint(vines,l=full,wild=wax).count==42)
        set(at-2-cols,0)
        for(n in 2..8)for(ripe in 2..n) {
            val bed=vines.copyOf().apply {
                this[3]=n;fill(0,4+3*n)
                for(i in ripe until n)this[6+i*3]=7
            }
            stars.clear()
            val art=paint(bed,l=full,wild=wax,b=stars)
            check(art.count==minOf(64,n*3+ripe*4+24))
            check((0 until art.count).count { art.flags[it]==LumenQuadBatch.TEX_SURVEYOR }==n)
            // Count the opaque white and mint shafts separately from the art.
            for(red in listOf(255,203))check((0 until art.count).count {
                art.flags[it]==LumenQuadBatch.TEX_SOLID && art.floats[it*16+8]==red/255f &&
                    art.floats[it*16+9]==1f
            }==ripe)
        }
        val neighbours=IntArray(28).apply {
            intArrayOf(0x43524231,2,1,2,x,y,15,x+1,y,8).copyInto(this)
        }
        set(at,35) // evolved Gilded Rot can take stone
        for(u in listOf(12f,16f,20f,24f,32f,44f,64f)) {
            val shapes=mutableSetOf<Int>()
            val still=paint(neighbours,u=u,wild=wax).floats
            for(time in 0L..120L step 5) {
                frames.clear()
                val sample=paint(neighbours,tick=time,u=u,wild=wax,b=frames)
                val f=sample.floats
                check(sample.count==38)
                for(i in 7 until 31) {
                    val k=16*i
                    check(sample.flags[i]==LumenQuadBatch.TEX_SOLID && f[k]<f[k+2] && f[k+1]<f[k+3])
                    check(f[k]>=8*u && f[k+2]<=9*u && f[k+1]>=6*u && f[k+3]<=7*u)
                    for(j in 2..6) {
                        val g=16*j
                        check(f[k+2]<=f[g] || f[k]>=f[g+2] || f[k+3]<=f[g+1] || f[k+1]>=f[g+3])
                    }
                }
                for(i in listOf(23,24,29,30)) {
                    val k=16*i
                    check(f[k+2]-f[k]>=.999f && f[k+3]-f[k+1]>=.999f)
                }
                shapes.add(f.copyOfRange(7*16,20*16).contentHashCode())
                for(k in 20*16 until 31*16)check(f[k]==still[k])
            }
            check(shapes.size==3)
        }
        set(at,25)
        repeat(8) { set(at+it-3,35) }
        val packed=paint(l=full,b=LumenQuadBatch(256,192))
        check(packed.count==64 && (0 until packed.count).count { packed.flags[it]==LumenQuadBatch.TEX_SURVEYOR }==8)
        val crowd=page.copyOf().apply { for(i in 0..7)this[6+i*3]=15 }
        val canopy=LumenQuadBatch(1536,320)
        panel.soil(canopy,272f,208f,x+.5,y-.5,32f,x+.5,y-.75,tiles,cols,rows,left,top,0,geo)
        canopy.waylights.blight(crowd)
        Lanternfen.shadow(canopy,tiles,cols,left,top,full,surface,0f,0f,32f,640,480)
        val front=paint(crowd,l=full)
        check(front.count==64 && canopy.dropped==0 && canopy.count>=front.count)
        check(front.floats.copyOf(64*16).contentEquals(canopy.floats.copyOf(64*16)))
        for(i in 5 until 29)check(front.floats[16*i]>=160f && front.floats[16*i+2]<=192f)
        page[6+7*3]=14
        val eight=paint(l=full)
        check(eight.count==40 && (0 until eight.count).count { eight.flags[it]==LumenQuadBatch.TEX_SURVEYOR }==8)
        // Eight ripe stems flank an uninfected sand/flint sign. Keep the
        // six flint strokes but skip the whole moth if it cannot fit.
        page[4+3*3]=x-4
        page[4+4*3]=x+5
        set(at-4,35)
        set(at+5,35)
        set(at,58)
        val mixed=paint(l=full)
        check(mixed.count==46)
        val pass=LumenQuadBatch(1536,320)
        panel.soil(pass,272f,208f,x+.5,y-.5,32f,x+.5,y-.75,tiles,cols,rows,left,top,0,geo)
        pass.waylights.blight(page)
        Lanternfen.shadow(pass,tiles,cols,left,top,full,surface,0f,0f,32f,640,480)
        check(pass.dropped==0 && pass.count>=mixed.count)
        val used=mixed.count*16
        check(pass.floats.copyOf(used).contentEquals(mixed.floats.copyOf(used)))
        println("SHUTTLE_PASS 1020 western perch cases, 7 zooms, 3 poses, occlusion, camera and 64/64 quads")
        println("BUTTON_MOUSE_PASS 19680 perch cases, 7 zooms, 3 poses, covered perch and 64/64 with Wax")
        println("BLIGHT_ART_PASS eight padded frames, 60 stages, occupied caps, cover, shadow, camera, 8 ripe flowers in 40 quads, with Wax in 56")
    }
}
