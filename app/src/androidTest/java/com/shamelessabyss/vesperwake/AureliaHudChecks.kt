// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas
import com.shamelessabyss.vesperwake.core.NightBox
import com.shamelessabyss.vesperwake.core.NightLayout
import com.shamelessabyss.vesperwake.core.adjusted
import com.shamelessabyss.vesperwake.core.duelPlates
import com.shamelessabyss.vesperwake.core.nightLayout
import com.shamelessabyss.vesperwake.core.overlaps
import com.shamelessabyss.vesperwake.core.record
import com.shamelessabyss.vesperwake.core.restore
import com.shamelessabyss.vesperwake.core.swapActions
import kotlin.math.ceil

/** A real Canvas crop of the upper HUD. No Activity, timers or game mutation. */
internal object AureliaHudChecks {
    private fun sightlines() {
        // Bounds of the crown in the seed 142 guest capture, less the 90px top inset.
        val crown=NightBox(291,104,216,81)
        for(mirror in listOf(false,true))for(scale in listOf(100,135)) {
            val regular=nightLayout(988,869,1.35f,false,mirror,scale).swapActions(5,7)
            val saved=regular.record()
            val dock=regular.dockBelt(mirror,65)
            val belt=dock.boxes[1]
            check(regular.boxes[1].overlaps(crown) && !belt.overlaps(crown))
            check(if(mirror)belt.x==6 else belt.x+belt.w==982)
            check(!checkNotNull(dock.noticeSpace(208,34)).overlaps(crown))
            check(dock.sightline==regular.boxes[1] && dock.duelPlates()==regular.duelPlates())
            check(dock.boxes.indices.all { it==1 || dock.boxes[it]==regular.boxes[it] })
            val moved=dock.adjusted(1,494,357,belt.h,65)
            check(moved.boxes[1].w==belt.w && moved.boxes[1].y!=belt.y)
            check(dock.restore(moved.record(),65)==moved)
            check(regular.record()==saved && regular.restore(saved,65)==regular)
            val lower=nightLayout(988,869,1.35f,true,mirror,scale)
            check(lower.dockBelt(mirror,65)===lower)
            val compact=nightLayout(720,1480,2f,false,mirror,scale)
            val small=compact.dockBelt(mirror,96)
            val edge=small.boxes[1]
            check(edge.h>=96 && edge.w==2*edge.h && small.duelPlates()==compact.duelPlates())
            check(small.boxes.indices.none { it!=1 && small.boxes[it].overlaps(edge) })
        }
        val blocked=nightLayout(988,869,1.35f,false,false,100)
            .adjusted(5,40,110,65,65).adjusted(7,946,110,65,65)
        check(blocked.dockBelt(false,65)===blocked)
    }
    fun interactionHints() {
        sightlines()
        val space=FieldNoticeSpace()
        fun inspect(deck:NightLayout,d:Float,required:Boolean=false) {
            val w=ceil(86*d).toInt()
            val h=ceil(20*d).toInt()
            space.begin(deck.width,deck.height)
            space.publish()
            check(deck.handHint(w,h,0,space,null)==null)
            for(prompt in 1..2) {
                val area=deck.handHint(w,h,prompt,space,null)
                if(required)checkNotNull(area)
                if(area==null)continue
                check(area.x>=0 && area.y>=0 && area.x+w<=deck.width && area.y+h<=deck.height)
                check(deck.boxes.none { it.w>0 && it.overlaps(area) })
                check(deck.handHint(w,h,prompt,space,area)?.overlaps(area)!=true)
                // A newly presented Vulkan readout owns the same pixels.
                space.begin(deck.width,deck.height)
                space.reserve(area.x.toFloat(),area.y.toFloat(),(area.x+w).toFloat(),(area.y+h).toFloat())
                space.publish()
                check(deck.handHint(w,h,prompt,space,null)?.let(space::blocks)!=true)
                space.begin(deck.width,deck.height)
                space.publish()
            }
        }
        for(mirror in listOf(false,true))for(lower in listOf(false,true)) {
            // Measured bow-return and Hollow Sun viewport, excluding insets.
            val fold=nightLayout(988,869,1.35f,lower,mirror,100)
            inspect(fold,1.35f,true)
            inspect(fold.dockBelt(mirror,65),1.35f,true)
            inspect(fold.swapActions(11,5),1.35f)
            inspect(nightLayout(720,1480,2f,lower,mirror,100),2f,true)
            inspect(nightLayout(720,1480,2f,lower,mirror,100).dockBelt(mirror,96),2f,true)
            for(scale in listOf(100,135))inspect(nightLayout(640,320,1f,lower,mirror,scale),1f,true)
        }
        val deck=nightLayout(988,869,1.35f,false,false,100).adjusted(11,640,704,74,65)
        val hand=deck.boxes[11]
        check(hand.w==74)
        check(deck.handHint(116,27,1,space,null)==null) // Previous orientation
        space.begin(deck.width,deck.height)
        space.publish()
        check(checkNotNull(deck.handHint(116,27,1,space,null)).y>=hand.y+hand.h)
        check(checkNotNull(deck.handHint(116,27,2,space,null)).y+27<=hand.y)
        space.begin(deck.width,deck.height)
        space.reserve(0f,0f,deck.width.toFloat(),deck.height.toFloat())
        space.publish()
        check(deck.handHint(116,27,1,space,null)==null)

        // Crop only the art. Equipment speech and the empty bow badge read the original mask.
        for(slot in WornSlot.entries)for(id in slot.patterns) {
            val bit=1 shl (id-1)
            val carried=slot==WornSlot.HAND || slot==WornSlot.AMMO || slot==WornSlot.SHIELD
            check(compactPortraitMask(bit)==if(carried)0 else bit)
        }
        val jacket=1 shl 7
        val bow=jacket or 2
        check(compactPortraitMask(bow or 4)==jacket && compactPortraitMask(bow)==jacket)
        check(NightPortrait.emptyBow(bow) && !NightPortrait.emptyBow(bow or 4))
    }

    fun verify() {
        interactionHints()
        StarwellDialChecks.verify()
        val layers=HorizonWindow()
        val page=intArrayOf(0x485a4e31,392,264,119539712,0,0,0,0,0,0,15,6,0,0,0,0,
            0,0,-48,6,25,6,256,264,264,136,256,512)
        val markers=layers.sample(1,788,25,1,264){page.copyInto(it);true}
        page[27]=512 or 1024
        val wards=layers.sample(1,789,25,2,264){page.copyInto(it);true}
        check(markers.none { it.guarded } && wards.any { it.guarded })
        fun frame(on:Boolean,hp:Int=78,phase:Int=0,open:Boolean=true):WaterRoad {
            val panel=IntArray(28).apply { this[0]=RootsPanel.QUERY; this[7]=hp }
            val roots=RootsPanel(if(open)1 else 0,panel,IntArray(0),IntArray(0))
            val wild=IntArray(28).apply {
                this[0]=0x574c4431
                if(phase>0) {
                    this[4]=180; this[11]=1; this[12]=152; this[14]=phase
                    this[15]=11; this[16]=5; this[19]=2
                }
            }
            val trail=IntArray(28).apply { this[27]=0x54524c31 }
            return WaterRoad(trail,1L,wild,roots,landmarks=if(on)wards else markers)
        }
        val hud=AureliaHud()
        val off=frame(false)
        val on=frame(true)
        check(hud.update(off,3))
        check(!hud.update(frame(false),3))
        check(hud.update(frame(false,79),3)) // Same heart count, different number.
        check(hud.update(off,3))
        fun inspect(deck:NightLayout) {
            val a=deck.boxes[0]
            val width=minOf(deck.width-a.x,a.w+4*deck.unit)
            val bitmap=Bitmap.createBitmap(width,a.h,Bitmap.Config.ARGB_8888)
            val canvas=Canvas(bitmap)
            canvas.translate(-a.x.toFloat(),-a.y.toFloat())
            fun crop():IntArray {
                bitmap.eraseColor(0)
                hud.draw(canvas,deck)
                return IntArray(width*a.h).also {bitmap.getPixels(it,0,width,0,0,width,a.h)}
            }
            val unguarded=crop()
            check(hud.update(on,3) && !hud.update(on,3))
            val lit=crop()
            check(crop().contentEquals(lit))
            var teal=0
            for(i in lit.indices)if(lit[i]!=unguarded[i]) {
                val x=i%width+a.x
                val y=i/width+a.y
                check(x>=a.x+a.w && x<a.x+a.w+3.65f*deck.unit)
                check(y<a.y+.32f*a.h || y>=a.y+.68f*a.h) { "Glint over life readout" }
                for(b in deck.boxes)check(x<b.x || x>=b.x+b.w || y<b.y || y>=b.y+b.h)
                val pixel=lit[i]
                if((pixel ushr 8 and 255)-(pixel ushr 16 and 255)>60 && pixel and 255>90)teal++
            }
            check(teal>=4)
            check(hud.update(off,3) && crop().contentEquals(unguarded))
            bitmap.recycle()
        }
        inspect(nightLayout(640,320,1f,false,true,135))
        inspect(nightLayout(720,1480,2f,false,false,100))
        inspect(nightLayout(1080,2300,3.3f,true,true,125)) // Text-only plaque.
        val fold=nightLayout(1800,2160,2.75f,false,false,100)
        inspect(fold)
        val moved=fold.adjusted(0,310,620,184,132)
        check(moved!==fold)
        inspect(moved)
        check(hud.update(frame(true,open=false),3))
        check(!hud.update(frame(true,open=false),3))
        check(hud.update(frame(true,open=false),2))
        for(phase in 1..5) {
            check(hud.update(frame(false,phase=phase),3))
            check(!hud.update(frame(true,phase=phase),3))
        }
        check(hud.update(on,3) && !hud.update(on,3))
        check(hud.update(null,3) && !hud.update(null,3))
    }
}
