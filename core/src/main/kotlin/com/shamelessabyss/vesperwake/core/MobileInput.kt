package com.shamelessabyss.vesperwake.core

import kotlin.math.hypot

data class StickPose(val originX:Double,val originY:Double,val dx:Double,val dy:Double,val radius:Double)
data class MobileIntent(val moveAxis:Double=0.0,val aimX:Double=0.0,val aimY:Double=0.0,
    val aimActive:Boolean=false,val mineRequested:Boolean=false,val pinchScale:Double=1.0,
    val moveStick:StickPose?=null,val aimStick:StickPose?=null,
    /** Normalized touch movement: negative is up, unaffected by movement sensitivity. */
    val moveVerticalAxis:Double=0.0,val moveHeld:Boolean=false,val aimHeld:Boolean=false,
    val point:WorldPoint?=null,val smart:Boolean=true,val locked:Boolean=false,
    val pickLane:ToolRay.PickLane=ToolRay.PickLane.NONE)

/** Keep sub-tile precision across camera motion. Quantize at the edit boundary only. */
data class WorldPoint(val x:Double,val y:Double) {
    val column get()=kotlin.math.floor(x).toInt()
    val row get()=kotlin.math.floor(y).toInt()
    companion object {
        fun project(px:Float,py:Float,mx:Float,my:Float,cx:Double,cy:Double,unit:Float):WorldPoint? {
            if(!unit.isFinite() || unit<=0f || !px.isFinite() || !py.isFinite() ||
                !cx.isFinite() || !cy.isFinite())return null
            return WorldPoint(cx+(px-mx)/unit,cy+(py-my)/unit)
        }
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
    private data class Contact(val role:Role,var ox:Double,var oy:Double,var x:Double,var y:Double,
        var engaged:Boolean=false,var sliding:Boolean=false,var lane:ToolRay.PickLane=ToolRay.PickLane.NONE)
    private val contacts=LinkedHashMap<Int,Contact>(MAX_POINTERS)
    private var width=0.0; private var height=0.0; private var reach=1.0; private var mirror=false
    private var thumbTop=.58; private var thumbSide=.42
    private var dead=DEAD_ZONE; private var sensitivity=1.0; private var fixed=false
    private var armed=false; private var automaticMining=false; private var mineHeld=false; private var pinchBase=0.0
    private var automaticReady=true
    private var anywhere=false
    private var aimGain=1.0
    private var follow=false
    private var smooth=false

    fun configure(width:Double,height:Double,radius:Double,mirrored:Boolean=false,
        thumbTopFraction:Double=.58,thumbSideFraction:Double=.42,deadZone:Double=DEAD_ZONE,gain:Double=1.0,fixed:Boolean=false,
        dragAnywhere:Boolean=false,aimSensitivity:Double=1.0,smoothMovement:Boolean=false,followThumb:Boolean=false) {
        require(width.isFinite() && height.isFinite() && radius.isFinite() && width in 1.0..1_000_000.0 && height in 1.0..1_000_000.0 && radius>0)
        require(thumbTopFraction in 0.0..0.95 && thumbSideFraction in .05.. .49 && deadZone in .02.. .60 && gain in .5..2.0)
        require(aimSensitivity in .5..1.75)
        val next=radius.coerceAtMost(minOf(width*.22,height*.37))
        if(this.width!=width || this.height!=height || reach!=next || mirror!=mirrored ||
            thumbTop!=thumbTopFraction || thumbSide!=thumbSideFraction || dead!=deadZone || sensitivity!=gain || this.fixed!=fixed ||
            anywhere!=dragAnywhere || aimGain!=aimSensitivity || smooth!=smoothMovement || follow!=followThumb) cancel()
        follow=followThumb
        anywhere=dragAnywhere; aimGain=aimSensitivity; smooth=smoothMovement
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
        if(!enabled) {
            mineHeld=false
            for(c in contacts.values)if(c.role==Role.AIM)c.lane=ToolRay.PickLane.NONE
        }
    }
    fun setMineHeld(held:Boolean) { mineHeld=held && armed }
    fun down(id:Int,x:Double,y:Double):Boolean {
        if(!eligible(id,x,y)) return false
        // The initial side owns this ID through crossings. Full-half gestures
        // start neutral and send relative motion to the same fixed base.
        val left=x<width*.5
        val role=if(left!=mirror) Role.MOVE else Role.AIM
        if(contacts.values.any{it.role==role}) return false
        val anchor=if(fixed && !anywhere) anchor(left) else StickPose(x,y,0.0,0.0,reach)
        if(fixed && !anywhere && hypot(x-anchor.originX,y-anchor.originY)>reach*1.16) return false
        contacts[id]=Contact(role,anchor.originX,anchor.originY,x,y)
        return move(id,x,y)
    }
    /** Opt-in pinch pointer. The caller must have excluded UI buttons before claiming it. */
    fun downSpare(id:Int,x:Double,y:Double):Boolean {
        if(!eligible(id,x,y) || contacts.values.count{it.role==Role.SPARE}>=2) return false
        contacts[id]=Contact(Role.SPARE,x,y,x,y)
        pinchBase=spareDistance()
        return true
    }
    private fun anchor(left:Boolean):StickPose {
        val edge=reach*1.25
        val x=(width*thumbSide*.46).coerceIn(edge,width*.5-edge.coerceAtMost(width*.20))
        val y=(height*(.27+thumbTop*.94)).coerceIn(edge,height-edge)
        return StickPose(if(left) x else width-x,y,0.0,0.0,reach)
    }
    /** Stable resting left-movement joystick base (mirrored when left-handed mode is enabled). */
    fun restingMoveStick():StickPose? {
        if(width<2.0 || height<2.0 || reach<=0.0) return null
        return anchor(left=!mirror)
    }
    private fun eligible(id:Int,x:Double,y:Double)=id>=0 && id !in contacts && contacts.size<MAX_POINTERS &&
        finite(x,y) && x>=0 && y>=0 && x<width && y<height
    fun move(id:Int,x:Double,y:Double):Boolean {
        val c=contacts[id] ?: return false
        if(!finite(x,y)) return false
        c.x=x.coerceIn(-width,2*width); c.y=y.coerceIn(-height,2*height)
        // A long drag should not require crossing the entire glass to
        // brake. Keep one radius under the thumb, without moving the aim
        // pivot, stealing another contact or changing fixed-grip profiles.
        var distance=hypot(c.x-c.ox,c.y-c.oy)/reach
        if(follow && !fixed && c.role==Role.MOVE && distance>1.0) {
            // An extrapolated edge sample must not relocate neutral
            // and swallow a small steering correction on the next frame.
            // Full speed still applies immediately, including on a flick.
            // Keep the whole normal thumb square, including diagonal
            // running jumps, anchored to the same neutral point.
            if(c.sliding || distance>1.5) {
                c.sliding=true
                c.ox=c.x-(c.x-c.ox)/distance
                c.oy=c.y-(c.y-c.oy)/distance
                distance=1.0
            }
        } else c.sliding=false
        // Hysteresis never moves the character inside the configured dead zone.
        c.engaged=distance>dead+if(fixed && !c.engaged) .02 else .0
        if(c.role==Role.AIM) {
            if(distance<=dead)automaticReady=true
            c.lane=if(c.engaged)c.lane.follow(c.x-c.ox,c.y-c.oy) else ToolRay.PickLane.NONE
        }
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
        var lane=ToolRay.PickLane.NONE
        var motion:StickPose?=if(fixed && width>0) anchor(!mirror) else null
        var aim:StickPose?=if(fixed && width>0) anchor(mirror) else null
        for(c in contacts.values) {
            if(c.role==Role.SPARE) continue
            val dx=c.x-c.ox; val dy=c.y-c.oy; val len=hypot(dx,dy)
            if(!len.isFinite()) continue
            val gain=if(c.role==Role.AIM) aimGain else 1.0
            val base=if(fixed) anchor((c.role==Role.MOVE)!=mirror) else StickPose(c.ox,c.oy,0.0,0.0,reach)
            val pose=if(len*gain>reach) base.copy(dx=dx/len*reach,dy=dy/len*reach)
                else base.copy(dx=dx*gain,dy=dy*gain)
            if(c.role==Role.MOVE) motion=pose else aim=pose
            if(!c.engaged || len<=reach*dead) continue
            if(c.role==Role.MOVE) {
                val amplitude=((len/reach-dead)/(1-dead)*sensitivity).coerceIn(0.0,1.0)
                // A narrow vertical channel absorbs lateral thumb tremor during
                // a deliberate upstroke. Continuous outside it, no sample lag.
                val axis=if(smooth && follow && !fixed) {
                    val ratio=dx/len
                    val zero=.075
                    kotlin.math.sign(ratio)*((kotlin.math.abs(ratio)-zero)/(1.0-zero)).coerceIn(0.0,1.0)
                } else dx/len
                move=axis*(if(smooth) amplitude*amplitude*(3-2*amplitude) else amplitude)
                val gestureAmplitude=((len/reach-dead)/(1-dead)).coerceIn(0.0,1.0)
                vertical=dy/len*gestureAmplitude
            } else {
                ax=dx/len; ay=dy/len; active=true; lane=c.lane
                autoMine=len*gain/reach>=AUTO_MINE_THRESHOLD
            }
        }
        val pinch=if(pinchBase>1.0) (spareDistance()/pinchBase).coerceIn(.7,1.6) else 1.0
        return MobileIntent(move,ax,ay,active,active&&armed&&(mineHeld || (automaticMining && automaticReady && autoMine)),
            pinch,motion,aim,vertical,contacts.values.any{it.role==Role.MOVE},contacts.values.any{it.role==Role.AIM},pickLane=lane)
        }
}
