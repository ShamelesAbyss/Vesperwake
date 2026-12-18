package com.shamelessabyss.vesperwake.core

import kotlin.math.hypot

data class StickPose(val originX:Double,val originY:Double,val dx:Double,val dy:Double,val radius:Double)
data class MobileIntent(val moveAxis:Double=0.0,val aimX:Double=0.0,val aimY:Double=0.0,
    val aimActive:Boolean=false,val mineRequested:Boolean=false,val pinchScale:Double=1.0,
    val moveStick:StickPose?=null,val aimStick:StickPose?=null,
    /** Normalized touch movement: negative is up, unaffected by movement sensitivity. */
    val moveVerticalAxis:Double=0.0) {

    /** Reuse the immutable touch sample if arbitration produces the same fields. */
    fun withResolvedAxes(moveAxis:Double,aimX:Double,aimY:Double,aimActive:Boolean,
        mineRequested:Boolean,aimStick:StickPose?):MobileIntent {
        if (this.moveAxis.toRawBits()==moveAxis.toRawBits() &&
            this.aimX.toRawBits()==aimX.toRawBits() && this.aimY.toRawBits()==aimY.toRawBits() &&
            this.aimActive==aimActive && this.mineRequested==mineRequested && this.aimStick===aimStick) return this
        return copy(moveAxis=moveAxis,aimX=aimX,aimY=aimY,aimActive=aimActive,
            mineRequested=mineRequested,aimStick=aimStick)
    }
}

/** Stable touch ownership on the Android UI lane; exchange only snapshots with simulation. */
class MobileInput {
    companion object {
        const val DEAD_ZONE=.18; const val MAX_POINTERS=4
        /** Aim remains available below this deliberate, radial mining threshold. */
        const val AUTO_MINE_THRESHOLD=.35
    }
    private enum class Role { MOVE, AIM, SPARE }
    private data class Contact(val role:Role,val ox:Double,val oy:Double,var x:Double,var y:Double)
    private val contacts=LinkedHashMap<Int,Contact>(MAX_POINTERS)
    private var width=0.0; private var height=0.0; private var reach=1.0; private var mirror=false
    private var thumbTop=.58; private var thumbSide=.42
    private var dead=DEAD_ZONE; private var sensitivity=1.0; private var fixed=false
    private var armed=false; private var automaticMining=false; private var mineHeld=false; private var pinchBase=0.0
    private var automaticReady=true

    fun configure(width:Double,height:Double,radius:Double,mirrored:Boolean=false,
        thumbTopFraction:Double=.58,thumbSideFraction:Double=.42,deadZone:Double=DEAD_ZONE,gain:Double=1.0,fixed:Boolean=false) {
        require(width.isFinite() && height.isFinite() && radius.isFinite() && width in 1.0..1_000_000.0 && height in 1.0..1_000_000.0 && radius>0)
        require(thumbTopFraction in 0.0..0.95 && thumbSideFraction in .05.. .49 && deadZone in .02.. .60 && gain in .5..2.0)
        val next=radius.coerceAtMost(minOf(width,height)/2)
        if(this.width!=width || this.height!=height || reach!=next || mirror!=mirrored ||
            thumbTop!=thumbTopFraction || thumbSide!=thumbSideFraction || dead!=deadZone || sensitivity!=gain || this.fixed!=fixed) cancel()
        this.width=width; this.height=height; reach=next; mirror=mirrored
        thumbTop=thumbTopFraction; thumbSide=thumbSideFraction; dead=deadZone; sensitivity=gain; this.fixed=fixed
    }

    /** Only Mine mode may arm this reducer. Legacy callers retain explicit hold-to-mine. */
    fun armMining(enabled:Boolean,automatic:Boolean=false) {
        val nextAutomatic=enabled && automatic
        if(nextAutomatic && !automaticMining) {
            automaticReady=contacts.values.none { it.role==Role.AIM && hypot(it.x-it.ox,it.y-it.oy)>reach*dead }
        }
        armed=enabled; automaticMining=nextAutomatic
        if(!enabled) mineHeld=false
    }
    fun setMineHeld(held:Boolean) { mineHeld=held && armed }
    fun down(id:Int,x:Double,y:Double):Boolean {
        if(!eligible(id,x,y)) return false
        // Floating sticks are born anywhere in their screen half. The side is
        // latched at pointer-down, so crossing the center never swaps roles.
        val left=x<width*.5
        // Fixed mode deliberately keeps its smaller, user-positioned activation
        // zones; it is an opt-in alternative to the full-screen floating grips.
        if(fixed && (y<height*thumbTop || (left && x>=width*thumbSide) ||
                (!left && x<width*(1-thumbSide)))) return false
        val role=if(left!=mirror) Role.MOVE else Role.AIM
        if(contacts.values.any{it.role==role}) return false
        val anchor=if(fixed) anchor(left) else StickPose(x,y,0.0,0.0,reach)
        if(fixed && hypot(x-anchor.originX,y-anchor.originY)>reach*1.5) return false
        contacts[id]=Contact(role,anchor.originX,anchor.originY,x,y)
        return true
    }
    /** Opt-in pinch pointer. The caller must have excluded UI buttons before claiming it. */
    fun downSpare(id:Int,x:Double,y:Double):Boolean {
        if(!eligible(id,x,y) || contacts.values.count{it.role==Role.SPARE}>=2) return false
        contacts[id]=Contact(Role.SPARE,x,y,x,y)
        pinchBase=spareDistance()
        return true
    }
    private fun anchor(left:Boolean):StickPose {
        val x=width*thumbSide*.46
        val y=height*(thumbTop+.74*(1-thumbTop))
        return StickPose(if(left) x else width-x,y,0.0,0.0,reach)
    }
    private fun eligible(id:Int,x:Double,y:Double)=id>=0 && id !in contacts && contacts.size<MAX_POINTERS &&
        finite(x,y) && x>=0 && y>=0 && x<width && y<height
    fun move(id:Int,x:Double,y:Double):Boolean {
        val c=contacts[id] ?: return false
        if(!finite(x,y)) return false
        c.x=x.coerceIn(-width,2*width); c.y=y.coerceIn(-height,2*height)
        if(c.role==Role.AIM && hypot(c.x-c.ox,c.y-c.oy)<=reach*dead) automaticReady=true
        if(c.role==Role.SPARE && pinchBase<=1.0) pinchBase=spareDistance()
        return true
    }
    fun up(id:Int):Boolean {
        val role=contacts.remove(id)?.role ?: return false
        if(role==Role.SPARE) pinchBase=spareDistance()
        if(role==Role.AIM) { mineHeld=false; automaticReady=true }
        return true
    }
    fun cancel() { contacts.clear(); pinchBase=0.0; armed=false; automaticMining=false; mineHeld=false; automaticReady=true }
    private fun finite(x:Double,y:Double)=x.isFinite() && y.isFinite()
    private fun spareDistance():Double {
        var p:Contact?=null
        for(c in contacts.values) if(c.role==Role.SPARE) {
            if(p!=null) return hypot(c.x-p.x,c.y-p.y)
            p=c
        }
        return 0.0
    }
    fun snapshot():MobileIntent {
        var move=0.0; var vertical=0.0; var ax=0.0; var ay=0.0; var active=false; var autoMine=false
        var motion:StickPose?=if(fixed && width>0) anchor(!mirror) else null
        var aim:StickPose?=if(fixed && width>0) anchor(mirror) else null
        for(c in contacts.values) {
            if(c.role==Role.SPARE) continue
            val dx=c.x-c.ox; val dy=c.y-c.oy; val len=hypot(dx,dy)
            if(!len.isFinite()) continue
            val scale=if(len>reach) reach/len else 1.0
            val pose=StickPose(c.ox,c.oy,dx*scale,dy*scale,reach)
            if(c.role==Role.MOVE) motion=pose else aim=pose
            if(len<=reach*dead) continue
            if(c.role==Role.MOVE) {
                val amplitude=((len/reach-dead)/(1-dead)*sensitivity).coerceIn(0.0,1.0)
                move=dx/len*amplitude
                val gestureAmplitude=((len/reach-dead)/(1-dead)).coerceIn(0.0,1.0)
                vertical=dy/len*gestureAmplitude
            } else {
                ax=dx/len; ay=dy/len; active=true
                autoMine=len/reach>=AUTO_MINE_THRESHOLD
            }
        }
        val pinch=if(pinchBase>1.0) (spareDistance()/pinchBase).coerceIn(.7,1.6) else 1.0
        return MobileIntent(move,ax,ay,active,active&&armed&&(mineHeld || (automaticMining && automaticReady && autoMine)),
            pinch,motion,aim,vertical)
        }
}
