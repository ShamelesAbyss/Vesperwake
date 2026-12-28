// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Art only. An Arsenal clip borrows the current Rust action's lifetime.
 * There is no animator, hit prediction or input timer in the renderer. */
internal class ArsenalClip(val first:Int,val count:Int,val contact:Int,private val pixels:IntArray) {
    // Map each portion separately so the release key survives short casts.
    fun frame(tick:Int,release:Int):Int {
        if(tick !in 1..23) return first
        val before=tick<release
        val start=if(before) first else first+contact
        val end=if(before) first+contact else first+count
        val elapsed=if(before) tick else tick-release
        val duration=if(before) release else 24-release
        val a=ArsenalFrames.poses
        var total=0
        for(i in start until end) total+=a[i*7+6]
        var time=total*elapsed/duration
        for(i in start until end) {
            time-=a[i*7+6]
            if(time<0) return i
        }
        return end-1
    }

    private fun color(v:Int)=0xff000000.toInt() or
        ((v ushr 8 and 15)*0x110000) or ((v ushr 4 and 15)*0x1100) or ((v and 15)*17)

    fun paint(portrait:IntArray) {
        val a=ArsenalFrames.poses
        val j=first*7
        val w=a[j+2]
        val base=(NightPortrait.Y+a[j+5])*NightPortrait.WIDTH+NightPortrait.X+a[j+4]
        for(v in pixels) {
            val i=v ushr 12
            portrait[base+(i/w)*NightPortrait.WIDTH+i%w]=color(v)
        }
    }

    /** Preserve the silhouette, including narrow diagonal edges when reducing.
     * Called on the dialog cache miss only. */
    fun badge():IntArray {
        val result=IntArray(32*32)
        val a=ArsenalFrames.poses
        val w=a[first*7+2]
        val h=a[first*7+3]
        val scale=30f/maxOf(w,h)
        val l=(32f-w*scale)/2
        val t=(32f-h*scale)/2
        for(v in pixels) {
            val i=v ushr 12
            val x=i%w
            val y=i/w
            val x0=(l+x*scale).toInt()
            val y0=(t+y*scale).toInt()
            val x1=maxOf(x0+1,(l+(x+1)*scale).toInt())
            val y1=maxOf(y0+1,(t+(y+1)*scale).toInt())
            for(py in y0 until y1) for(px in x0 until x1) result[py*32+px]=color(v)
        }
        return result
    }
}

internal object ArsenalArt {
    // The first image is contact. Fold the staff back over the palm,
    // using the shaft center at the wrist row of each cropped Foundry cel.
    private val staffFrame=intArrayOf(11,14,16,18,20,21)
    private val staffGrip=intArrayOf(8,9,10,12,13,13)

    fun hand(worn:Int):ArsenalClip?=when {
        worn.hasKit(1)->ArsenalFrames.pose1
        worn.hasKit(13)->ArsenalFrames.pose13
        worn.hasKit(15)->ArsenalFrames.pose15
        worn.hasKit(28)->ArsenalFrames.pose28
        else->null
    }

    fun paintPortrait(pixels:IntArray,worn:Int) {
        if(worn.hasKit(6)) ArsenalFrames.pose6.paint(pixels)
        hand(worn)?.paint(pixels)
    }

    // Two-handed Reed. Keep the stowed buckler behind the rear glove
    // and outside the swinging lantern, even at deepest compression.
    fun pack(b:LumenQuadBatch,x:Float,y:Float,scale:Float,left:Boolean) {
        val grip=x+scale*(if(left)6 else -19)
        b.rect(grip,y-6*scale,grip+13*scale,y-scale,0xff211934.toInt(),LumenQuadBatch.FLAG_CRITICAL)
        b.rect(grip,y-5*scale,grip+13*scale,y-3*scale,0xffba754e.toInt(),LumenQuadBatch.FLAG_CRITICAL)
        if(b.artReady)place(b,x,y-4*scale,scale,left,ArsenalFrames.pose6.first,-8)
        else kitBlocks(1 shl 5,false) { l,t,w,h,c ->
            val a=x+scale*(if(left)8-l-w else l-8)
            val d=y+scale*(t-4)
            b.rect(a,d,a+w*scale,d+h*scale,c,LumenQuadBatch.FLAG_CRITICAL)
        }
    }

    fun draw(b:LumenQuadBatch,s:RootsPanel,x:Float,y:Float,scale:Float,left:Boolean,
             wild:IntArray?,animate:Boolean,fieldRecovery:Int=0,handX:Int=0,weaponDrop:Int=0,
             shieldFollow:Boolean=false,channel:Int=-1) {
        val weapon=hand(s.worn)
        val raised=s.guarding in 1..24
        val casting=animate && channel in 6..11 && weapon===ArsenalFrames.pose28
        var front=-1
        if(s.worn.hasKit(6)) {
            val shield=ArsenalFrames.pose6
            val pose=if(animate && raised) shield.frame(24-s.guarding,7) else shield.first
            // Carry a braced shield outside the shaft. Keep the stowed one behind it.
            if(casting) {
                // Keep the rim clear of the eyes as the elbow rises.
                // At rest the shield stays on the back, not on the grip.
                val body=TrailPose.entries[TrailPose.CHANNEL_0.ordinal+channel-6]
                if(raised)place(b,x,y,scale,left,pose,29+handX)
                else place(b,x,y+(body.chest-body.handY)*scale,scale,left,pose,-2)
            } else if(raised && shieldFollow && weapon!=null) front=pose
            else place(b,x,y,scale,left,pose,if(raised && shieldFollow) 26+handX else if(raised) 24 else 0)
        }
        if(weapon==null)return
        var pose=weapon.first
        var grip=handX
        if(casting) {
            val phase=channel-6
            pose=weapon.first+staffFrame[phase]
            grip+=11-staffGrip[phase]
        } else if(animate && fieldRecovery in 1..20 && wild!=null && wild.size==28 &&
            wild[0]==0x574c4431 && wild[14]==0) {
            // Field action has already resolved on Rust's tick. Start at
            // contact, then return the actual weapon as recovery expires.
            val release=if(s.worn.hasKit(28)) 12 else 6
            pose=weapon.frame((24-fieldRecovery*2).coerceAtLeast(release),release)
        } else if(animate && wild!=null && wild.size>=15 && wild[0]==0x574c4431 && wild[14] in 1..4) {
            val flash=wild[5] ushr 6 and 31
            val dealt=wild[5] ushr 11 and 4095
            val burst=s.castWord ushr 12 and 15
            val age=s.castWord ushr 4 and 255
            if(s.castWord and 15==6 && s.worn.hasKit(28)) {
                pose=weapon.frame(if(burst>0) 24-burst else minOf(age,11),12)
            } else if(flash in 1..24 && dealt>0) {
                pose=weapon.frame(25-flash,6)
            }
        }
        place(b,x,y+scale*weaponDrop,scale,left,pose,grip)
        if(front>=0)place(b,x,y,scale,left,front,26+handX)
    }

    // Horizontal cuts of the existing Reed. Each pivot sits on the
    // forearm rather than inheriting the standing swing's rotation.
    fun charge(b:LumenQuadBatch,p:TrailPose,x:Float,y:Float,s:Float,left:Boolean) {
        val frame=when(p.chargeStep){0->7;1->8;2->6;3->5;else->4}
        val drop=when(frame){4->0;5->2;else->3}
        place(b,x,y+(p.handY+drop)*s,s,left,ArsenalFrames.pose1.first+frame,p.handX+14)
    }

    fun hook(b:LumenQuadBatch,x:Float,y:Float,s:Float,left:Boolean,frame:Int,shift:Int) {
        place(b,x,y,s,left,ArsenalFrames.pose15.first+frame,shift)
    }

    private fun place(b:LumenQuadBatch,x:Float,y:Float,scale:Float,left:Boolean,pose:Int,shift:Int) {
        // Vulkan's foundry::scene converts these legacy 512-unit coordinates
        // to UVs on the combined scene + bodies page after HUD admission.
        val a=ArsenalFrames.poses
        val j=pose*7
        val w=a[j+2]
        val h=a[j+3]
        val offset=a[j+4]+shift
        val x0=x+scale*(if(left) -offset-w else offset)
        val y0=y+scale*a[j+5]
        val l=a[j]/512f
        val r=(a[j]+w)/512f
        b.textured(x0,y0,x0+scale*w,y0+scale*h,if(left) r else l,a[j+1]/512f,
            if(left) l else r,(a[j+1]+h)/512f,-1,LumenQuadBatch.TEX_SCENE or LumenQuadBatch.FLAG_CRITICAL)
    }
}
