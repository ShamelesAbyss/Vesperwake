// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

// A running backswing can carry the bowstring through the visor. At eye
// height the raised horn reaches one texel behind its pivot. The level
// string clears the same edge three texels earlier.
internal fun TrailPose.bowHandX(tilt:Int):Int=when {
    !gait && !arcfall -> handX
    tilt<0 -> maxOf(handX,headX)
    tilt==0 -> maxOf(handX,headX-3)
    else -> handX
}

// On a kit change during the low turn, a tall replacement weapon must
// clear the visor. The fitted blades use their painted grips instead.
// Long upright grips must follow the forward shoulder during a pivot.
// A level Reed thrust is already clear of the visor at the glove.
private fun TrailPose.readyX(worn:Int)=if(silk || crown || crosscut || snare || ((rainruff || pivot || highstep || downstep || sailstep) && !worn.hasKit(1)))
    maxOf(handX,headX+3) else handX

/** The same 32 by 48 pose coordinates as HeroPixels. Read the native worn
 * mask only. A tool swing takes the hand back for the duration of the edit. */
internal fun RootsPanel.outfit(b:LumenQuadBatch,x:Float,y:Float,u:Float,left:Boolean,frame:Int,busy:Boolean,
    wild:IntArray?=null,animate:Boolean=true,pose:TrailPose=TrailPose.NORMAL,fieldRecovery:Int=0,
    shot:Fletching?=null,release:TrailPose?=null,wing:Boolean=false):Boolean {
    val scale=u/32f
    val bob=if(pose!=TrailPose.NORMAL) 0 else when(frame){5,9,12,13,19->-1;18->-2;21,23->1;22->3;else->0}
    // Keep the hands free on the winch and when feeling the way along
    // the floor. The equipped weapon and buckler stay on the pack.
    val stowed=pose.spellStep in 0..5 || pose.working || pose.rope || pose.lowstep || pose.tidehand || pose.recurve || pose.lastwick || pose.shear || pose.slip || pose.swimming || pose.bridle || (busy && !pose.combat)
    val useArt=b.artReady && !stowed
    val wingover=wing && worn.hasKit(15) && !busy && WingoverArt.fits(pose)
    if((wingover || pose.courser && worn.hasKit(1)) && useArt) {
        if(worn.hasKit(6))ArsenalArt.pack(b,x,y+pose.chest*scale,scale,left)
        kitWear(worn,pose) { l,t,w,h,c ->
            val a=x+scale*(if(left)-l-w else l)
            val d=y+scale*(t+pose.chest)
            b.rect(a,d,a+w*scale,d+h*scale,c,LumenQuadBatch.FLAG_CRITICAL)
        }
        if(wingover)WingoverArt.draw(b,pose,x,y,scale,left)
        else ArsenalArt.charge(b,pose,x,y,scale,left)
        beltLamp(b,pose,x,y,scale,left)
        return true
    }
    // Locomotion owns the grip. The accepted shot owns the tilt and string.
    if((pose.snare && worn.hasKit(15) || pose.maul && worn.hasKit(16) || pose.shorthaft && worn.hasKit(1) ||
            (pose.silk || pose.crown) && worn.hasKit(13) || pose.crosscut && worn.hasKit(14)) && !stowed && (animate || pose.bellvault) && !busy) {
        if((pose.shorthaft || pose.silk || pose.crown || pose.crosscut || pose.snare) && worn.hasKit(6)) ArsenalArt.pack(b,x,y+pose.chest*scale,scale,left)
        kitWear(worn,pose) { l,t,w,h,c ->
            val a=x+scale*(if(left)-l-w else l)
            val d=y+scale*(t+pose.chest)
            b.rect(a,d,a+w*scale,d+h*scale,c,LumenQuadBatch.FLAG_CRITICAL)
        }
        when {
            pose.snare -> SnareArt.draw(b,pose,x,y,scale,left)
            pose.shorthaft -> ShorthaftArt.draw(b,pose,x,y,scale,left)
            pose.crosscut -> CrosscutArt.draw(b,pose,x,y,scale,left)
            pose.silk || pose.crown -> {
                if(worn!=(1 shl 12))beltLamp(b,pose,x,y,scale,left)
                if(pose.crown)CrowncutArt.draw(b,pose,x,y,scale,left)
                else SilkcutArt.draw(b,pose,x,y,scale,left)
            }
            else -> MaulArt.draw(b,pose,x,y,scale,left)
        }
        return true
    }
    val bow=when {
        pose.archery -> pose
        pose.gait || pose.arcfall -> release
        else -> null
    }
    val anchor=if(bow!=null)pose.bowHandX(bow.tilt) else pose.handX
    val extend=anchor>pose.handX
    if(bow!=null && bow.archery && shot!=null && animate && !busy && worn.hasKit(shot.weapon) &&
        shot.tilt==bow.tilt && b.canFitScene(if(extend)38 else 36)) {
        // Put armor down first. It retains its critical budget and the
        // gloves take the weapon only if its entire silhouette fits.
        kitWear(worn,pose) { l,t,w,h,c ->
            val a=x+scale*(if(left)-l-w else l)
            val d=y+scale*(t+pose.chest)
            b.rect(a,d,a+w*scale,d+h*scale,c,LumenQuadBatch.FLAG_CRITICAL)
        }
        // Check the remaining physical room again after critical armor.
        // Emit the leather sleeve directly under the animated bracer.
        val fits=!extend || b.canFitScene(38)
        if(extend && fits) {
            val l=x+scale*(if(left)-12-anchor else 11+pose.handX)
            val r=x+scale*(if(left)-11-pose.handX else 12+anchor)
            val d=y+pose.handY*scale
            b.rect(l,d-2*scale,r,d+3*scale,0xff201933.toInt())
            b.rect(l,d-scale,r,d+2*scale,0xff604367.toInt())
        }
        val painted=fits && FletchingArt.draw(b,x+(if(left)-1 else 1)*(11.5f+anchor)*scale,
            y+(.5f+pose.handY)*scale,u,left,bow.recoil,shot.weapon,shot.arrow,bow.tilt)
        if(painted)return true
        // A full batch can exhaust physical slots while fitting armor.
        // Use just the grip in this case, never repeat the wardrobe.
        return kitBlocks(1 shl (shot.weapon-1),false,false,pose,pose.handY) { l,t,w,h,c ->
            val a=x+scale*(if(left)-l-w else l)
            val d=y+scale*(t+pose.handY)
            b.rect(a,d,a+w*scale,d+h*scale,c,LumenQuadBatch.FLAG_CRITICAL)
        }
    }
    val grip=when {
        pose.spellStep in 6..11 && !worn.hasKit(28) -> 0
        pose.maul && !worn.hasKit(16) -> 0
        pose.shorthaft || pose.silk || pose.crown || pose.crosscut || pose.snare -> 0
        pose.archery && !worn.hasKit(2) && !worn.hasKit(23) && !worn.hasKit(26) -> 0
        pose.lowstep || pose.lastwick -> minOf(8,pose.chest)
        stowed -> pose.chest
        pose.combat || pose.alive -> pose.handY
        !pose.low || useArt && (worn.hasKit(1) || worn.hasKit(28)) -> 0
        else -> 3
    }
    val holding=kitBlocks(worn,stowed,useArt,pose,grip) { l,t,w,h,c ->
        val a=x+scale*(if(left)-l-w else l)
        val d=y+scale*(t+bob+grip)
        val edge=if(pose.lastwick)minOf(d+h*scale,y+21*scale) else d+h*scale
        if(edge>d)b.rect(a,d,a+w*scale,edge,c,LumenQuadBatch.FLAG_CRITICAL)
    }
    if(pose.lastStep in 4..6 && worn!=1 shl 6)foldedVisor(b,pose,x,y,scale,left,worn)
    if((pose.highline || pose.lowstep || pose.tidehand || pose.recurve || pose.lastwick) && worn!=0)beltLamp(b,pose,x,y,scale,left)
    if(pose.tidehand)TidehandArt.draw(b,pose,x,y,scale,left)
    if(pose.lowstep && worn!=0) {
        val l=TrailSheet.palmX(pose)*TrailSheet.U
        val r=l+9*TrailSheet.U
        val t=TrailSheet.palmY(pose)*TrailSheet.V
        val a=x+scale*(if(left)-16-pose.handX else 7+pose.handX)
        val d=y+scale*(pose.handY-4)
        b.textured(a,d,a+9*scale,d+7*scale,if(left)r else l,t,if(left)l else r,t+7*TrailSheet.V,
            -1,LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL)
    }
    if(useArt) ArsenalArt.draw(b,this,x,y+(bob+grip)*scale,scale,left,wild,animate,
        if(pose==TrailPose.NORMAL || pose.alive || pose.spear || pose==TrailPose.LUNGE || pose==TrailPose.COIL) fieldRecovery else 0,pose.readyX(worn),
        // Seat the horizontal Reed on its pivot. Keep a replacement
        // staff above the floor without lifting the cuff over the eyes.
        when {
            worn.hasKit(1) && (pose==TrailPose.FLECHE || pose==TrailPose.EXTEND) -> 3
            (pose.silk || pose.crown || pose.crosscut || pose.snare || (pose.highstep && grip==0)) && worn.hasKit(28) -> -1
            else -> 0
        },pose.buckler,
        if(animate && !busy)pose.spellStep else -1)
    // Expose the raised wrist and cage outside the shield and quiver.
    if(pose.shearStep in 5..7 && worn!=0) {
        // The harvest passes over the breastplate and into the cage.
        val l=(TrailSheet.left(pose)+24+pose.handX)*TrailSheet.U
        val r=l+7*TrailSheet.U
        val t=(TrailSheet.top(pose)+21+pose.handY)*TrailSheet.V
        val a=x+scale*(if(left)-15-pose.handX else 8+pose.handX)
        val d=y+scale*(pose.handY-3)
        b.textured(a,d,a+7*scale,d+7*scale,if(left)r else l,t,if(left)l else r,t+7*TrailSheet.V,
            -1,LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL)
    }
    if((pose.rainruff || pose.tallow || pose.shear || pose.slip || pose.swimming || pose.bridle || pose.highstep || pose.downstep || pose.sailstep || pose.snare || pose.zenith || pose.sounding) && worn!=0)beltLamp(b,pose,x,y,scale,left)
    return holding
}

private fun foldedVisor(b:LumenQuadBatch,pose:TrailPose,x:Float,y:Float,scale:Float,left:Boolean,worn:Int) {
    // Chin in front of the folded jacket. Restore the visor from
    // the actual dyed cel, then fasten the headpiece above it.
    val l=(TrailSheet.left(pose)+8+pose.headX)*TrailSheet.U
    val r=l+18*TrailSheet.U
    val t=(TrailSheet.top(pose)+3+pose.headY)*TrailSheet.V
    val a=x+scale*(if(left)-10-pose.headX else pose.headX-8)
    val d=y+scale*(pose.headY-21)
    b.textured(a,d,a+18*scale,d+14*scale,if(left)r else l,t,if(left)l else r,t+14*TrailSheet.V,
        -1,LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL)
    if(worn.hasKit(7))kitWear(1 shl 6,pose) { dx,dy,w,h,c ->
        val hx=x+scale*(if(left)-dx-w else dx)
        val hy=y+scale*(dy+pose.chest)
        b.rect(hx,hy,hx+w*scale,hy+h*scale,c,LumenQuadBatch.FLAG_CRITICAL)
    }
}

// The lantern swings outside the rear knee and quiver. Reuse the
// fitted cage from this exact cel so dyes and facing stay intact.
private fun beltLamp(b:LumenQuadBatch,pose:TrailPose,x:Float,y:Float,scale:Float,left:Boolean) {
    val l=(TrailSheet.left(pose)+pose.lampX)*TrailSheet.U
    val r=l+6*TrailSheet.U
    val t=(TrailSheet.top(pose)+pose.lampY)*TrailSheet.V
    val a=x+scale*(if(left)10-pose.lampX else pose.lampX-16)
    val d=y+scale*(pose.lampY-24)
    b.textured(a,d,a+6*scale,d+9*scale,if(left)r else l,t,if(left)l else r,t+9*TrailSheet.V,
        -1,LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL)
}

internal fun Int.hasKit(id:Int)=this and (1 shl(id-1))!=0

// A primitive callback keeps the packet small enough for Android and
// avoids allocating boxed coordinates and colors per outfit rectangle.
internal fun interface KitBlock {
    operator fun invoke(l:Int,t:Int,w:Int,h:Int,color:Int)
}

private fun packedKit(worn:Int,pose:TrailPose,block:KitBlock) {
    val brass=0xffefae61.toInt()
    val ink=0xff211934.toInt()
    val silver=0xffaff4df.toInt()
    val ash=0xff855059.toInt()
    val dusk=0xff534369.toInt()
    val jewel=0xff59cfbf.toInt()
    // Active mining and placement retain the hand. Keep an equipped
    // weapon on the pack instead of dropping its silhouette entirely.
    val sling=pose.highline || pose.lowstep || pose.tidehand || pose.recurve || pose.lastwick || pose.shear || pose.slip || pose.swimming || pose.bridle
    val mount=when {
        worn.hasKit(26) -> {
            block(-19,-21,4,31,ash)
            block(-18,-21,1,22,silver)
            block(-26,-15,18,3,brass)
            block(-26,-13,2,5,jewel)
            block(-10,-13,2,5,jewel)
            -19
        }
        worn.hasKit(27) -> {
            block(-18,-10,3,20,ash)
            block(-24,-14,9,4,jewel)
            block(-26,-12,3,7,silver)
            block(-25,-6,4,2,silver)
            -18
        }
        worn.hasKit(28) -> {
            block(-19,-24,3,37,dusk)
            block(-22,-30,9,8,brass)
            block(-24,-24,13,2,silver)
            block(-19,-22,3,4,jewel)
            -19
        }
        worn.hasKit(2) || worn.hasKit(23) -> {
            val rim=if(worn.hasKit(23)) silver else brass
            block(-16,-16,1,29,dusk)
            for(i in 0..2){
                block(-18-i*2,-16+i*4,3,5,rim)
                block(-18-i*2,9-i*4,3,5,rim)
            }
            block(-23,-4,3,7,ash)
            -22
        }
        worn.hasKit(1) || worn.hasKit(15) || worn.hasKit(16) -> {
            if(sling)block(-20,-24,4,36,ink)
            block(-19,-24,2,36,ash)
            if(sling)block(-18,-23,1,34,brass)
            block(-19,-9,2,5,brass)
            if(worn.hasKit(16)) {
                block(-24,-26,13,8,ink); block(-23,-25,11,5,brass);block(-20,-25,5,5,ash)
            } else {
                block(-21,-28,6,7,jewel)
                if(sling) {
                    block(-20,-30,4,8,jewel)
                    block(-20,-22,4,2,brass)
                }
                block(-19,-32,2,9,silver)
                if(worn.hasKit(15)) {block(-25,-27,5,3,brass);block(-26,-29,3,9,silver)}
            }
            -19
        }
        worn.hasKit(13) || worn.hasKit(14) -> {
            val paired=worn.hasKit(14)
            for(n in 0..(if(paired)1 else 0)) {
                val grip=-16-n*5
                block(grip,-15,3,9,ash);block(grip-2,-9,7,3,brass)
                block(grip,-6,3,if(paired)11 else 17,dusk)
                block(grip,-6,1,if(paired)11 else 17,brass)
            }
            if(paired) -21 else -16
        }
        else -> 0
    }
    if(sling && worn.hasKit(6)) {
        // The winch takes both hands. Hang the boss outside the
        // stowed haft, high enough for the lamp to swing underneath.
        block(-23,-5,17,3,ink)
        block(-22,-4,15,1,brass)
        block(-28,-8,11,10,ink)
        block(-26,-10,7,14,ink)
        block(-27,-7,9,8,brass)
        block(-25,-9,5,12,brass)
        block(-26,-6,7,6,dusk)
        block(-24,-6,3,6,jewel)
        block(-25,-4,5,2,ash)
        block(-23,-4,2,2,silver)
    } else if(mount!=0 && (pose.spell || sling)) {
        // Keep the swinging lamp visible below a narrow shoulder sling.
        block(mount,-5,-mount-8,3,ink)
        block(mount,-4,-mount-8,1,ash)
        block(mount,-6,2,5,brass)
        block(-11,-5,2,3,silver)
    } else if(mount!=0) {
        block(mount,-3,-mount-4,6,ink)
        block(mount,-2,-mount-4,3,ash)
        block(mount+1,-2,3,2,brass)
        block(-8,-2,2,4,silver)
    }
}

/** The portrait and field share right-facing pixels. Mirror and bob are
 * applied at the final placement, never by mutating equipped slot IDs. */
internal fun kitBlocks(worn:Int,busy:Boolean,foundry:Boolean=false,
    pose:TrailPose=TrailPose.NORMAL,grip:Int=0,block:KitBlock):Boolean {
    val brass=0xffefae61.toInt()
    val ink=0xff211934.toInt()
    val silver=0xffaff4df.toInt()
    val ash=0xff855059.toInt()
    val dusk=0xff534369.toInt()
    val jewel=0xff59cfbf.toInt()
    kitWear(worn,pose) { l,t,w,h,c -> block(l,t+pose.chest-grip,w,h,c) }
    if(pose.rope && !pose.highline && worn.hasKit(6)) {
        block(-19,-5,10,12,ink)
        block(-18,-4,8,9,brass)
        block(-16,-2,4,5,ash)
        block(-15,0,2,2,silver)
    }
    if(busy) {
        // At the bottom of a fall the strapped pack tips onto the
        // ground. Keep its pixel grid intact by turning every rectangle
        // around the same pivot, including the buckler and its straps.
        if(pose.lastStep in 4..6) packedKit(worn,pose) { dx,dy,w,h,color ->
            block(dy-9,-dx-w-15,h,w,color)
        } else packedKit(worn,pose,block)
        return false
    }
    if(worn.hasKit(6) && !foundry){
        val shield=if(pose.buckler)8+pose.handX else if(pose.guard)7 else -17
        block(shield,-4,12,16,ink)
        block(shield+1,-3,10,12,brass)
        block(shield+3,0,6,6,ash)
        block(shield+5,2,2,2,silver)
    }
    // The channeling glove already reaches the moving Foundry shaft.
    // A horizontal forearm extension here would cover the lifted elbow.
    if(pose.spellStep in 6..11 && worn.hasKit(28)) {
        if(!foundry) {
            // The fallback crescent clears the visor on the low return.
            val x=11+pose.handX
            block(x-1,-20,3,39,ink)
            block(x,-19,1,37,ash)
            block(x-1,17,3,3,brass)
            block(x,18,1,3,silver)
            block(x-2,-3,5,2,brass)
            block(x-2,1,5,2,ash)
            block(x-2,-22,5,4,dusk)
            block(x-2,-20,5,1,brass)
            block(x-4,-27,2,6,brass)
            block(x-3,-29,3,3,brass)
            block(x-1,-30,4,2,silver)
            block(x-3,-23,7,2,brass)
            block(x+3,-24,2,2,silver)
            block(x,-27,3,4,jewel)
            block(x+1,-26,3,2,silver)
        }
        return true
    }
    // Keep the pack, armor and shield on their own anchors. Shift the
    // forward wrist and the entire grip together, before mirroring.
    // Carry the rear knife point down outside the lantern. Its glove
    // follows the far wrist, even as the front arm swings past the visor.
    val reverse=worn.hasKit(14) && (pose.gait || pose.rainruff || pose.pivot || pose.highstep || pose.downstep || pose.sailstep ||
        pose.arcfall || pose.slot in 12..17)
    if(reverse) {
        val rear=if(worn.hasKit(6)) -20 else pose.lampX-19
        val wrist=minOf(1,pose.lampY-27)-grip
        block(rear+1,wrist-2,pose.lampX-12-rear,4,ink)
        block(rear+2,wrist-1,6,2,brass)
        block(rear,wrist-5,3,11,ash)
        block(rear-1,wrist-1,5,3,brass)
        block(rear,wrist-6,3,2,jewel)
        block(rear-4,wrist+4,11,3,brass)
        block(rear-1,wrist+6,5,12,silver)
        block(rear+2,wrist+6,2,12,jewel)
        block(rear,wrist+18,3,2,silver)
    }
    // A travelling tuck raises the glove three pixels. Slide the long
    // haft down through that glove to keep its point inside the top margin.
    val tuck=pose.wading || pose.rainruff || pose.snare || pose.sailstep || ((pose.pivot || pose.highstep || pose.downstep) && !worn.hasKit(1))
    return kitHand(worn,foundry,ink,brass,ash,dusk,silver,jewel,tuck,reverse) { l,t,w,h,c ->
        block(l+pose.readyX(worn),t,w,h,c)
    }
}

private inline fun kitHand(worn:Int,foundry:Boolean,ink:Int,brass:Int,ash:Int,dusk:Int,
    silver:Int,jewel:Int,wading:Boolean,reverse:Boolean,block:(Int,Int,Int,Int,Int)->Unit):Boolean {
    val bow=worn.hasKit(2) || worn.hasKit(23)
    if(bow || worn.hasKit(1) || worn.hasKit(13) || worn.hasKit(14) || worn.hasKit(15) ||
        worn.hasKit(16) || worn.hasKit(26) || worn.hasKit(27) || worn.hasKit(28)) {
        // Bridge the fixed 32px atlas forearm up to each actual weapon grip.
        val grip=if(bow) 21 else 14
        block(5,-3,grip-3,6,ink)
        block(6,-2,grip-6,3,dusk)
        block(grip-5,-2,2,4,brass)
        if(worn.hasKit(14) && !reverse) {block(-13,-2,7,4,ink);block(-12,-1,6,2,brass)}
    }
    if(foundry && ArsenalArt.hand(worn)!=null) return true
    if(worn.hasKit(26)) {
        // The raised grip brings the stock up to eye level. Tuck it
        // past the visor without moving the bolt or bow.
        val stock=if(wading)11 else 7
        block(stock,-6,33-stock,5,ink)
        block(stock+1,-5,31-stock,3,ash)
        block(14,-3,4,8,brass)
        block(26,-14,3,21,brass)
        for(d in -1..1 step 2) {
            block(22,-5+d*10,6,2,silver)
            block(20,-5+d*9,3,2,jewel)
            block(19,-4+minOf(0,d*9),1,10,dusk)
        }
        if(worn.hasKit(3)||worn.hasKit(4)||worn.hasKit(5)){
            block(16,-7,18,2,brass)
            block(32,-8,4,4,when { worn.hasKit(5)->silver;worn.hasKit(4)->jewel;else->ash })
        }
        return true
    }
    if(worn.hasKit(27)){
        block(14,-15,3,23,ash)
        block(13,-5,5,2,brass)
        block(13,5,5,2,jewel)
        block(12,-20,6,8,jewel)
        block(15,-23,11,5,jewel)
        block(17,-24,8,2,silver)
        block(24,-22,5,6,silver)
        block(28,-19,3,8,silver)
        block(26,-13,3,5,silver)
        block(23,-10,4,2,silver)
        return true
    }
    if(worn.hasKit(28)){
        block(14,-33,3,50,dusk)
        block(13,-3,5,5,brass)
        block(13,14,5,3,jewel)
        block(11,-34,9,10,ash)
        block(9,-30,13,8,brass)
        block(7,-24,17,3,silver)
        block(11,-30,2,6,silver)
        block(14,-36,3,5,jewel)
        block(14,-21,3,4,jewel)
        block(if(wading)11 else 9,-18,2,6,brass)
        block(20,-18,2,8,brass)
        return true
    }
    if(bow){
        val limb=if(worn.hasKit(23))silver else brass
        block(13,-20,1,39,silver)
        for(i in 0..3){
            block(14+i*2,-20+i*4,3,5,limb)
            block(14+i*2,14-i*4,3,5,limb)
        }
        block(21,-5,3,9,ash)
        block(20,0,5,3,brass)
        block(21,2,3,1,silver)
        if(worn.hasKit(3)||worn.hasKit(4)||worn.hasKit(5)){
            block(11,-2,19,2,brass)
            block(11,-4,4,2,ash)
            block(11,0,4,2,ash)
            when {
                worn.hasKit(5) -> {
                    block(28,-5,3,8,silver)
                    block(31,-3,3,4,silver)
                    block(34,-2,2,2,silver)
                    block(15,-3,2,4,silver)
                }
                worn.hasKit(4) -> {
                    block(28,-4,4,6,jewel)
                    block(32,-2,2,2,jewel)
                    block(15,-3,2,4,jewel)
                }
                else -> block(29,-3,3,4,ash)
            }
        }
        return true
    }
    if(worn.hasKit(13)||worn.hasKit(14)){
        for(d in -1..1 step 2){
            if(d<0 && (!worn.hasKit(14) || reverse))continue
            block(14*d,-6,3,11,ash)
            block(14*d-1,-2,5,3,brass)
            block(14*d,4,3,2,jewel)
            val inset=if(wading && d>0)1 else 0
            block(14*d-4+inset,-7,11-inset,3,brass)
            val len=if(worn.hasKit(14))12 else 22
            block(14*d-1,-6-len,5,len,silver)
            block(14*d+2,-6-len,2,len,jewel)
            block(14*d,-8-len,3,2,silver)
        }
        return true
    }
    if(worn.hasKit(1)||worn.hasKit(15)||worn.hasKit(16)){
        // Choke up on the long haft without changing its length or
        // lifting the blade beyond the available overhead margin.
        val shift=if(wading && !worn.hasKit(16))4 else 0
        block(14,-28+shift,3,44,ash)
        block(15,-26+shift,1,40,0xffcc8651.toInt())
        block(14,-8,3,7,brass)
        block(13,-2,5,3,brass)
        block(14,15+shift,3,2,jewel)
        if(worn.hasKit(16)){
            block(5,-28,21,12,ink)
            block(6,-27,19,8,brass)
            block(10,-27,11,8,ash)
        }else{
            block(11,-32+shift,9,8,jewel)
            block(13,-36+shift,5,9,silver)
            block(15,-40+shift,2,7,silver)
            if(worn.hasKit(15)){
                block(18,-31+shift,9,4,brass)
                block(24,-33+shift,4,13,silver)
            }
        }
        return true
    }
    return false
}

// The jacket, hood and each boot have separate anchors. Keep their
// authored pixel dimensions through crouch, stride and suspended poses.
internal inline fun kitWear(worn:Int,pose:TrailPose,block:(Int,Int,Int,Int,Int)->Unit) {
    val brass=0xffefae61.toInt()
    val ink=0xff211934.toInt()
    val silver=0xffaff4df.toInt()
    val ash=0xff855059.toInt()
    val dusk=0xff534369.toInt()
    val jewel=0xff59cfbf.toInt()
    if(worn.hasKit(21)){
        val tail=if(pose.highline || pose.lowstep || pose.tidehand || pose.recurve || pose.lastwick || pose.shear || pose.slip || pose.swimming || pose.bridle || pose.highstep || pose.downstep || pose.sailstep || pose.snare)-27 else -23
        val lift=if(pose.lowstep || pose.lastwick)maxOf(0,pose.chest-8) else 0
        for(i in 0..3){
            block(tail+i*3,-18+i*6-lift,5,10,if(i%2==0)silver else jewel)
            block(tail+i*3,-8+i*6-lift,5,2,dusk)
        }
    }
    if(worn.hasKit(7) && (pose.lastStep !in 4..6 || worn==1 shl 6)){
        val dx=pose.headX
        val dy=pose.headY-pose.chest
        block(dx-8,dy-21,14,4,ink)
        block(dx-10,dy-19,18,4,0xff29726e.toInt())
        block(dx-10,dy-18,19,2,jewel)
        block(dx-11,dy-16,4,10,0xff2d696e.toInt())
        block(dx-9,dy-20,6,2,jewel)
        block(dx-9,dy-16,1,7,brass)
        block(dx+5,dy-18,2,3,silver)
    }
    if(worn.hasKit(8) || worn.hasKit(22)){
        block(-7,-4,14,12,if(worn.hasKit(22))dusk else ash)
        for(i in 0..2)block(-6,i*4-3,12-i*2,2,if(worn.hasKit(22))silver else brass)
    }
    if(worn.hasKit(9) || worn.hasKit(10)) for(i in 0..1) {
        val cx=(if(i==0) pose.heel else pose.toe)-16
        val foot=(if(i==0) pose.heelY else pose.toeY)-24-pose.chest
        if(worn.hasKit(9)) {
            val arc=pose.arc
            if(arc==null && pose.gait) {
                val near=i!=0
                block(pose.strideKneeX(near)-18,pose.strideKneeY(near)-26-pose.chest,5,5,jewel)
            } else if(arc==null)block(cx-2,foot-(if(pose.low)8 else 11),5,5,jewel)
            else {
                // A tucked knee can be ahead of its boot by an entire
                // shin. Keep the knee plate on the joint, not the toe.
                val kneeX=if(i==0)arc.rearX else arc.leadX
                val kneeY=if(i==0)arc.rearY else arc.leadY
                block(kneeX-18,kneeY-26-pose.chest,5,5,jewel)
            }
        }
        if(worn.hasKit(10)) block(cx-2,foot-5,7,3,brass)
    }
    // A complete set has a linked sash with an eight-point clasp. Keep
    // the silhouette readable at rest, including reduced-motion play.
    if(worn.hasKit(7) && (worn.hasKit(8) || worn.hasKit(22)) && worn.hasKit(9) && worn.hasKit(10)){
        val thread=if(worn.hasKit(22))silver else brass
        for(i in 0..3)block(-7+i*3,5-i*2,4,2,thread)
        block(-8,0,7,5,ink)
        block(-7,2,5,1,silver)
        block(-5,0,1,5,silver)
    }
    if(worn.hasKit(11) || worn.hasKit(24) || worn.hasKit(25)){
        block(1,-5,5,6,ink)
        block(2,-4,3,4,when{worn.hasKit(24)->silver;worn.hasKit(25)->brass;else->jewel})
    }
    // Loaded shafts remain visible even when the bow is out of hand.
    if(worn.hasKit(3) || worn.hasKit(4) || worn.hasKit(5)){
        val flight=when { worn.hasKit(5)->silver; worn.hasKit(4)->jewel; else->brass }
        block(-15,-6,6,11,ink)
        block(-14,-5,4,9,ash)
        block(-15,-4,6,2,brass)
        for(n in 0..1) {
            block(-15+n*3,-12+n*2,1,7,brass)
            block(-16+n*3,-13+n*2,3,3,flight)
        }
    }
}

/** Item 15. The fork and the recurved tooth belong to the same rigid
 * haft. Bake in the spare seventh-row strip behind the fitted arms, then
 * mirror the entire grip in one critical Surveyor quad on both art paths. */
internal object SnareArt {
    private const val TOP=314
    private const val INK=0xff201932.toInt()
    private const val GOLD=0xffffbd64.toInt()
    private const val LIGHT=0xfffff6d0.toInt()
    private const val JADE=0xff62e4c7.toInt()
    private const val SEA=0xff396587.toInt()
    private fun cell(i:Int)=1586+72*i
    fun foreground(p:TrailPose)=TOP*TrailSheet.WIDTH+cell(p.snareStep)
    private val pointX=intArrayOf(45,49,43,34,32)
    private val pointY=intArrayOf(-13,0,8,-5,-18)
    private val alongX=intArrayOf(92,100,99,98,82)
    private val alongY=intArrayOf(-39,-8,12,-22,-57)
    fun tipX(p:TrailPose)=pointX[p.snareStep]
    fun tipY(p:TrailPose)=pointY[p.snareStep]

    // Read from the cutting point back to the collar. A daylight gap
    // separates the recurved inner tooth from the binding on the shaft.
    private val bill=arrayOf(
        ".......######.....",
        ".....##mmmmmm##...",
        "..##.#msssswww##..",
        "..gg##mswwssggwww#",
        "##wggrwwggrsssmwww",
        "..gg##mswgrrrsmw#.",
        "..##.#mss###rsmw#.",
        "......###..#ssmw#.",
        "...........#smw#..",
        "......w#..#ssmw#..",
        "......ww##ssmw#...",
        "......wsmsmmw#....",
        "......#wwww##.....",
        ".......####......."
    )
    internal fun pigment(a:Int,b:Int):Int {
        if(a< -49 || a>4790)return 0
        if(a<1750 && b in -449..949) {
            when(bill[(b+450)/100][17-(a+50)/100]) {
                '#' -> return INK
                'w' -> return LIGHT
                'm' -> return JADE
                's' -> return SEA
                'g' -> return GOLD
                'r' -> return 0xffb95649.toInt()
            }
        }
        val edge=kotlin.math.abs(b)
        if(a<1410 || edge>215)return 0
        if(a>=4410 || a in 1740..1910)return when {
            edge>160 || a>4700 -> INK
            b<0 -> LIGHT
            a<4500 -> GOLD
            else -> JADE
        }
        if(edge>175)return 0
        if(edge>104)return INK
        if(a in 2170..2690 && ((a+b)/140)%2==0)return JADE
        if(a in 3160..3280 || a in 3930..4040)return GOLD
        return if(b<0)0xffd39367.toInt() else 0xff79415a.toInt()
    }
    fun bake(page:IntArray) {
        for(p in TrailPose.entries)if(p.snare) {
            val i=p.snareStep
            val base=foreground(p)
            for(y in -24..21)for(x in -16..51) {
                val k=base+(24+y)*TrailSheet.WIDTH+x+16
                // Both sleeves, the bracers and belt lamp were drawn
                // during the fitting pass. Keep those pigments in front.
                if(page[k]!=0)continue
                val u=tipX(p)-x
                val v=tipY(p)-y
                page[k]=pigment(u*alongX[i]+v*alongY[i],u*alongY[i]-v*alongX[i])
            }
        }
    }
    fun draw(b:LumenQuadBatch,p:TrailPose,x:Float,y:Float,scale:Float,left:Boolean) {
        val l=cell(p.snareStep)*TrailSheet.U
        val r=(cell(p.snareStep)+68)*TrailSheet.U
        val a=x-(if(left)52 else 16)*scale
        val t=y-24*scale
        b.textured(a,t,a+68*scale,t+46*scale,if(left)r else l,TOP*TrailSheet.V,
            if(left)l else r,(TOP+46)*TrailSheet.V,-1,
            LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL)
    }
}
