// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.NightBox
import com.shamelessabyss.vesperwake.core.adjusted
import com.shamelessabyss.vesperwake.core.overlaps
import com.shamelessabyss.vesperwake.core.NightLayout
import com.shamelessabyss.vesperwake.core.nightLayout

/** Host JVM. Exercise the real Vulkan encoder, including the debug receipt count. */
internal object FieldCaptionChecks {
    @JvmStatic fun main(args:Array<String>) {
        val font=LumenUiAtlas.bake()
        val batch=LumenQuadBatch(256,96)
        val space=FieldNoticeSpace()
        val lines=listOf("Aim at a block and hold Use", "Weapon drawn   /   Hold lock to sheathe",
            "Echo Chime   /   3 stone   /   permanent choice",
            "Longpoint   /   Plant your feet and aim straight",
            "Lost footing   /   Move now or set a lamp", "Saved", "Firefly · West 8")
        var cases=0
        for((width,d) in listOf(320 to 1f,1080 to 2.625f,988 to 1.375f,1840 to 2f))
            for(anchor in listOf(-80f,width*.5f,width+80f))
                for(room in listOf(0f,32*d))for(priority in listOf(false,true))for(label in lines) {
                    batch.clear()
                    space.begin(width,1700)
                    val top=80*d
                    val count=FieldCaption.status(batch,font,label,width,d,anchor,top,room,priority,space)
                    space.publish()
                    val glyphs=label.filter { it!=' ' }
                    check(count==glyphs.length && batch.count==count+5)
                    check(batch.criticalDrops==0 && batch.dropped==0)
                    for(i in 0 until batch.count) {
                        val q=i*16
                        val f=batch.floats
                        check(f[q]>=-.001f && f[q+2]<=width+.001f && f[q+2]>f[q])
                        check(f[q+1]>=top-4*d-.001f && f[q+3]<=top+maxOf(13*d,room)+4*d+.001f)
                        if(i<5)continue
                        val glyph=font.glyph(glyphs[i-5])
                        check(f[q+4]==glyph.u0 && f[q+5]==glyph.v0)
                        check(space.blocks(NightBox(f[q].toInt(),f[q+1].toInt(),1,1)))
                    }
                    cases++
                }
        val tip="Stand clear while it grows, then prune for bait"
        for(mirror in listOf(false,true)) {
            val plain=nightLayout(988,869,1.35f,false,mirror,100)
            val deck=plain.dockBelt(mirror,65)
            val belt=deck.boxes[1]
            check(deck.sightline!=null && belt.w==260)
            val name="Flooded Clay Chambers · Rain"
            val width=font.measureWidth(name,1f)
            val em=minOf(15f*1.35f,988*.42f/width)
            val len=font.measureWidth(name,em)
            val gap=4*1.35f
            fun arrival(layout:NightLayout)=FieldCaption.arrivalX(layout,len,em,gap)
            val x=arrival(deck)
            val head=deck.boxes[0]
            check(x-gap>=head.x+head.w+deck.unit*3.65f && x+len+gap<=deck.boxes[2].x)
            // Both controls can be dragged below the original header.
            // The priority status row remains fixed there, even after a remap.
            val lowered=deck.adjusted(1,belt.x+belt.w/2,375,65,65)
                .adjusted(0,38,224,65,65)
            check(lowered.boxes[1].y==343 && lowered.boxes[0].y==192)
            check(arrival(lowered)<0f)
            check(arrival(plain)<0f)
            check(arrival(deck.copy(boxes=deck.boxes+NightBox(490,14,60,52)))<0f)
            check(FieldCaption.arrivalX(deck,490f,em,gap)<0f)
            val y=head.y+(head.h-em)*.5f
            batch.clear()
            space.begin(988,869)
            space.reserve(x-gap,y-gap,x+len+gap,y+em+gap)
            FieldCaption.backing(batch,x-gap,y-gap,x+len+gap,y+em+gap,gap*.33f,FieldCaption.JADE,name.length)
            batch.text(font,name,x,y,em,FieldCaption.PEARL,LumenQuadBatch.FLAG_CRITICAL)
            space.publish()
            val title=name.filter { it!=' ' }
            check(batch.count==title.length+5 && batch.dropped==0 && batch.criticalDrops==0)
            check(!space.blocks(checkNotNull(deck.sightline)) && !space.blocks(belt))
            for(i in 0 until batch.count) {
                val q=i*16
                val f=batch.floats
                check(f[q]>=head.x+head.w+deck.unit*3.65f && f[q+2]<=deck.boxes[2].x)
                check(f[q+1]>=head.y && f[q+3]<=head.y+head.h)
                if(i<5)continue
                val glyph=font.glyph(title[i-5])
                check(f[q+4]==glyph.u0 && f[q+5]==glyph.v0)
            }
            batch.clear()
            space.begin(988,869)
            fun paint(layout:NightLayout)=FieldCaption.groveAside(batch,font,tip,1.35f,layout,space)
            check(paint(plain)==null)
            val obstruction=NightBox(if(mirror)840 else 20,belt.y,65,65)
            check(paint(deck.copy(boxes=deck.boxes+obstruction))==null)
            check(FieldCaption.groveAside(batch,font,"M".repeat(62),1.35f,deck,space)==null)
            check(batch.count==0)
            val chars=tip.filter { it!=' ' }
            check(paint(deck)==chars.length && batch.count==chars.length+5)
            space.publish()
            check(!space.blocks(NightBox(390,90,208,146)))
            check(!space.blocks(belt))
            for(i in 0 until batch.count){
                val q=i*16
                val f=batch.floats
                check(if(mirror)f[q]>=650 else f[q+2]<=338)
                check(f[q+1]>=belt.y && f[q+3]<=belt.y+belt.h)
                if(i<5)continue
                val glyph=font.glyph(chars[i-5])
                check(f[q+4]==glyph.u0 && f[q+5]==glyph.v0)
            }
        }
        // Sweep real portrait, unfolded and landscape decks, plus both
        // choices of hand, permitted belt positions and button scales.
        var docks=0
        var clear=0
        val place="Flooded Clay Chambers · Rain"
        for((w,h) in listOf(720 to 1560,988 to 869,1080 to 2400,1840 to 2208,
            2208 to 1840,1200 to 720,2560 to 1440,320 to 480))
            for(d in floatArrayOf(1f,1.35f,2f,2.625f,3f,3.5f))
                for(mirror in listOf(true,false))for(lower in listOf(true,false))
                    for(size in intArrayOf(100,110,125,135)) {
                        val minimum=kotlin.math.ceil(d*48).toInt()
                        if(w<5*minimum || h<5*minimum)continue
                        val deck=nightLayout(w,h,d,lower,mirror,size).dockBelt(mirror,minimum)
                        val em=minOf(15*d,w*.42f/font.measureWidth(place,1f))
                        val len=font.measureWidth(place,em)
                        val gap=d*4
                        val x=FieldCaption.arrivalX(deck,len,em,gap)
                        if(deck.sightline!=null)docks++ else check(x<0f)
                        if(x<0)continue
                        val head=deck.boxes.first()
                        val y=head.y+(head.h-em)*.5f
                        check(x-gap>=head.x+head.w+deck.unit*3.65f && x+len+gap<=w)
                        val banner=NightBox((x-gap).toInt(),(y-gap).toInt(),
                            kotlin.math.ceil(len+2*gap).toInt()+1,kotlin.math.ceil(em+2*gap).toInt()+1)
                        for(b in deck.boxes)if(b.w>0 && b.h>0)
                            check(!b.overlaps(banner))
                        check(!checkNotNull(deck.sightline).overlaps(banner))
                        clear++
                    }
        check(docks>clear && clear>0)
        println("ARRIVAL_WINDOW_PASS $clear of $docks docked, other layouts keep the regular caption")
        val message=lines[1]
        val ink=message.count { it!=' ' }
        val full=LumenQuadBatch(ink+1,ink+1)
        check(FieldCaption.status(full,font,message,320,1f,160f,80f,40f,true,null)==ink)
        check(full.count==ink+1 && full.criticalDrops==0 && full.dropped==0)
        println("FIELD_CAPTION_PASS $cases layouts plus saturated scene")
    }
}
