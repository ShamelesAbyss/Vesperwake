// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.widget.*
import com.shamelessabyss.vesperwake.core.*
import kotlin.math.*

/** Owns input intent only. Edits are submitted through the gameplay lane. */
internal class AureliaCursor(private val context:Context,private val beforeChange:()->Unit={}) {
    private val prefs=context.getSharedPreferences("night_hud",0)
    private val names=listOf("Exploration","Combat","Building","Mining","Custom")
    private val grids=listOf("Off","Local","All","Building","Mining")
    private var display=""
    private val key get()="aim_${display}_$profile"
    @Volatile var profile=0;private set
    val profileName get()=names[profile]
    @Volatile var showHook=true;private set
    @Volatile var smart=true;private set
    @Volatile var fire=true;private set
    @Volatile var movement=true;private set
    private val fieldLock=java.util.concurrent.atomic.AtomicReference<PatrolLock?>()
    val patrol get()=fieldLock.get()
    val locked get()=boss!=0 || patrol!=null
    @Volatile var grid=0;private set
    @Volatile var opacity=28;private set
    @Volatile var sensitivity=100;private set
    @Volatile var dead=15;private set
    @Volatile private var lift=0
    private var steady=true
    private var nudge=true
    @Volatile var miningPath=ToolRay.MiningPath.SINGLE;private set
    private val floating=FloatingAim()
    @Volatile var encounter=AimEncounter(null)
        private set
    private var inDuel=false
    private val memory=WorldAimMemory()
    private val contact=WorldContact()
    @Volatile private var pinned=false
    @Volatile private var centered=false
    @Volatile private var finishing=false
    @Volatile var direct=false;private set
    @Volatile var held=false;private set
    @Volatile var dragging=false;private set
    @Volatile private var pressed=0L
    @Volatile private var boss=0
    private var touchOffset=0
    private var cameraX=0.0
    private var cameraY=0.0
    private var mx=0f
    private var my=0f
    private var unit=0f
    @Volatile var lastTouch=0L;private set
    private var presetRevision=-1
    fun pane(suffix:String) {
        val revision=ControlPresets.revision
        if(display==suffix && revision==presetRevision)return
        presetRevision=revision
        display=suffix
        profile=prefs.getInt("current_$display",0).coerceIn(0,4)
        load()
    }
    private fun load(samePane:Boolean=false) {
        cancel(samePane)
        lift=prefs.getInt(key+"lift",0).coerceIn(0,4)
        steady=prefs.getBoolean(key+"steady",profile!=1)
        nudge=prefs.getBoolean(key+"nudge",profile!=1)
        val defaultPath=when(profile){
            0 -> ToolRay.MiningPath.SINGLE
            3 -> ToolRay.MiningPath.WALK
            else -> ToolRay.MiningPath.FREE
        }
        miningPath=ToolRay.MiningPath.entries.getOrNull(prefs.getInt(key+"pickPath",defaultPath.ordinal)) ?: defaultPath
        showHook=prefs.getBoolean(key+"hook",true)
        smart=prefs.getBoolean(key+"smart",profile!=2)
        fire=prefs.getBoolean(key+"fire",profile!=2)
        movement=prefs.getBoolean(key+"move",profile==0)
        grid=prefs.getInt(key+"grid",if(profile==2)3 else 0).coerceIn(0,4)
        opacity=prefs.getInt(key+"alpha",28).coerceIn(5,65)
        dead=prefs.getInt(key+"dead",15).coerceIn(5,45)
        sensitivity=prefs.getInt(key+"gain",100).coerceIn(50,175)
    }
    fun cycle() {
        beforeChange()
        profile=(profile+1)%names.size
        prefs.edit().putInt("current_$display",profile).apply()
        load(samePane=true)
        message(names[profile])
    }
    private var notice:Toast?=null
    fun message(label:String) {
        notice?.cancel()
        notice=Toast.makeText(context,label,Toast.LENGTH_SHORT).apply { show() }
    }
    fun toggleSmart(){
        beforeChange()
        stroke?.cancel()
        release()
        smart=!smart
        prefs.edit().putBoolean(key+"smart",smart).apply()
        message(if(smart)"Smart Cursor" else "Manual Cursor")
    }
    fun toggleFire(){
        beforeChange()
        stroke?.cancel()
        release()
        fire=!fire
        prefs.edit().putBoolean(key+"fire",fire).apply()
        message(if(fire)"Aim and Use" else "Aim Only")
    }
    private fun unlock(){boss=0;fieldLock.set(null)}
    fun dropPatrol(){fieldLock.set(null)}
    fun follow(previous:PatrolLock,next:PatrolLock?) {
        // Only the matching press may retire a lock. Never carry a held
        // attack into an empty direction or an encounter transition.
        if(fieldLock.compareAndSet(previous,next) && next==null)held=false
    }
    fun lock(road:WaterRoad?,enemy:PatrolLock?,armed:Boolean) {
        if(locked){unlock();release();message("Lock released");return}
        if(direct || dragging || held){message("Release aim to lock");return}
        val w=road?.wild
        when {
            w!=null && w[14] in 1..3 && w[11] in 1..10 -> {
                boss=w[11]
                message("Tracking "+road.boss())
            }
            enemy!=null && armed -> {
                fieldLock.set(enemy)
                message("Tracking patrol   /   "+enemy.hp+" HP")
            }
            else -> {
                message(if(armed)"No hostile patrol in sight" else "Hold Target lock to draw your weapon")
                return
            }
        }
        memory.clear();pinned=false
    }
    fun settings(owner:Activity):AlertDialog {
        val dp=owner.resources.displayMetrics.density
        fun px(n:Int)=(n*dp+.5f).toInt()
        val form=LinearLayout(owner).apply {orientation=LinearLayout.VERTICAL;setPadding(px(18),px(4),px(18),px(12))}
        fun heading(title:String) {
            form.addView(TextView(owner).apply {
                FieldworkSkin.heading(this)
                text=title
                setPadding(0,px(12),0,px(4))
            })
        }
        fun hint(label:String) {
            form.addView(TextView(owner).apply {
                text=label
                setTextColor(FieldworkSkin.dim)
                setPadding(0,px(4),0,px(8))
            })
        }
        val pad=AimPractice(owner,!smart)
        heading("Try your aim")
        hint("Drag here. Gold follows your thumb. The diamond shows your aim. Inside the amber ring, the cursor rests.")
        form.addView(pad,LinearLayout.LayoutParams(-1,px(112)))
        fun adjust(name:String,initial:Int,low:Int,high:Int,change:(Int)->Unit={}):SeekBar {
            val caption=TextView(owner).apply {
                setTextColor(FieldworkSkin.seaGlass)
                setPadding(0,px(6),0,0)
            }
            form.addView(caption)
            return SeekBar(owner).apply {
                max=high-low
                minimumHeight=px(44)
                thumbTintList=android.content.res.ColorStateList.valueOf(FieldworkSkin.amber)
                progressTintList=android.content.res.ColorStateList.valueOf(FieldworkSkin.seaGlass)
                progress=initial-low
                fun update(n:Int) {
                    caption.text="$name   $n%"
                    contentDescription="$name, $n percent"
                    change(n)
                }
                update(initial)
                setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s:SeekBar,p:Int,user:Boolean)=update(p+low)
                    override fun onStartTrackingTouch(s:SeekBar){}
                    override fun onStopTrackingTouch(s:SeekBar){}
                })
                form.addView(this)
            }
        }
        var currentZone=dead
        val gain=adjust("Attack stick sensitivity",sensitivity,50,175){ pad.tune(currentZone,it) }
        val zone=adjust("Attack stick dead zone",dead,5,45){ currentZone=it; pad.tune(it,gain.progress+50) }
        heading("Direction and reach")
        hint("The arrow on Use follows your aim. A hollow arrow means Aim Only. Tap Use to confirm. On a controller, aim with the right stick and press R1 to use.")
        hint("Hold Target lock to draw or sheathe your weapon. Tap it to track a hostile. In Aim and Use, a locked strike starts on touch.")

        val move=CheckBox(owner).apply { text="Movement Stick Aim";isChecked=movement;form.addView(this) }
        val hook=CheckBox(owner).apply { text="Preview grapple anchor";isChecked=showHook;form.addView(this) }
        val holdTile=CheckBox(owner).apply {
            text="Keep touched tile while walking outside hunts"
            isChecked=steady
            form.addView(this)
        }
        form.addView(TextView(owner).apply {
            text="Hold still to keep the tile. Drag to retarget. Turn off to aim under your finger as the world moves."
        })
        val refine=CheckBox(owner).apply {
            text="Manual Cursor · drag Use to refine a tapped point"
            isChecked=nudge
            form.addView(this)
        }
        form.addView(TextView(owner).apply {
            text="Tap the world in Aim Only, then nudge up to two tiles per drag. Tap Use to confirm."
        })
        heading("Smart mining")
        val pick=Spinner(owner,Spinner.MODE_DROPDOWN).apply {
            FieldworkSkin.options(this,arrayOf(
                "Free angle","Single tile","Walking tunnel"))
            contentDescription="Smart pick"
            setSelection(miningPath.ordinal)
            form.addView(this)
        }
        hint("Single tile keeps a straight row or shaft. Walking tunnel clears headroom first. Aim diagonally for a free angle. World taps stay exact.")
        heading("Touch and tile grid")
        val contact=Spinner(owner,Spinner.MODE_DROPDOWN).apply {
            FieldworkSkin.options(this,arrayOf(
                "Touch aim · use global offset","Touch aim · under finger",
                "Touch aim · 1 tile above","Touch aim · 2 tiles above","Touch aim · 3 tiles above"))
            setSelection(lift);form.addView(this)
        }
        val gridChoice=Spinner(owner,Spinner.MODE_DROPDOWN).apply {
            FieldworkSkin.options(this,grids.map {"Tile grid · $it"}.toTypedArray())
            setSelection(grid);form.addView(this)
        }
        val alpha=adjust("Grid opacity",opacity,5,65)
        val id=key
        return FieldworkSkin.builder(owner).setTitle(names[profile]+" · targeting")
            .setView(ScrollView(owner).apply {addView(form)})
            .setNegativeButton("Cancel",null).setPositiveButton("Save"){_,_->
                prefs.edit().putBoolean(id+"hook",hook.isChecked).putInt(id+"lift",contact.selectedItemPosition).putBoolean(id+"move",move.isChecked).putInt(id+"grid",gridChoice.selectedItemPosition)
                    .putBoolean(id+"steady",holdTile.isChecked).putBoolean(id+"nudge",refine.isChecked)
                    .putInt(id+"pickPath",pick.selectedItemPosition)
                    .putInt(id+"alpha",alpha.progress+5).putInt(id+"gain",gain.progress+50)
                    .putInt(id+"dead",zone.progress+5).apply()
                if(id==key)load()
            }.create()
    }
    fun camera(x:Double,y:Double,midX:Float,midY:Float,size:Float,road:WaterRoad?) {
        if(!encounter.matches(road)) {
            // Retire the old attack before publishing the next encounter.
            // Keep the walking thumb and leave the aim stick needing neutral.
            cancel(samePane=true)
            beforeChange()
            encounter=AimEncounter(road)
        }
        inDuel=road?.duel==true
        val changed=x!=cameraX || y!=cameraY || midX!=mx || midY!=my || size!=unit
        cameraX=x;cameraY=y;mx=midX;my=midY;unit=size
        if(changed && direct)sample(SystemClock.uptimeMillis())
        if(boss!=0 && (road?.wild?.get(11)!=boss || road?.wild?.get(14) !in 1..3))boss=0
    }
    fun cancel(samePane:Boolean=false){
        stroke?.cancel()
        stroke=null
        if(samePane)contact.retire() else {contact.cancel();unit=0f}
        direct=false;held=false;dragging=false;memory.clear()
        unlock();centered=false;pinned=false
    }
    private fun shortPress()=SystemClock.uptimeMillis()-pressed<125
    // One identity per physical contact, including a flick entirely between two ticks.
    @Volatile var stroke:StrikePress?=null
        private set
    // Aim Only confirms the selected point on a later touch. A bearing
    // inherited from walking or tracking is never a manual selection.
    fun confirmsPoint(intent:MobileIntent,x:Double,y:Double):Boolean =
        !fire && !locked && !intent.locked && intent.point!=null &&
            intent.point==memory.target(x,y,false,SystemClock.uptimeMillis())

    fun press(combat:Boolean=false){
        stroke=if(combat)StrikePress() else null
        contact.disarm()
        pressed=SystemClock.uptimeMillis()
        floating.begin(if(nudge && !smart && pinned && !inDuel)memory.target(0.0,0.0,false,pressed) else null)
        finishing=false;dragging=false;lastTouch=pressed;held=true
    }
    fun release(){
        stroke=null
        contact.disarm()
        if(dragging)memory.release(SystemClock.uptimeMillis())
        held=false;dragging=false;centered=false
    }
    /** Consume the owner's final sample before deciding to commit.
     * A single quick release may carry the entire gesture. An already
     * working pick must never get another tap when its owner lifts. */
    fun finish(dx:Float,dy:Float,air:Boolean):Boolean {
        if(!held || finishing)return false
        finishing=true
        val wasDragging=dragging
        drag(dx,dy)
        if(centered || dragging && !fire || !dragging && stroke?.onDown==true)return false
        return !air || (!wasDragging || stroke!=null) && (!fire || shortPress())
    }
    fun drag(x:Float,y:Float) {
        if(!held)return
        val ray=floating.steer(x,y,dead,sensitivity,!smart)
        if(ray==null){
            centered=dragging
            return
        }
        val continuing=dragging && !centered
        centered=false
        contact.retire();direct=false
        unlock()
        pinned=floating.absolute
        lastTouch=SystemClock.uptimeMillis()
        if(pinned)memory.pin(ray,lastTouch) else memory.steer(ray,lastTouch,continuing)
        stroke?.steered=true
        dragging=true
    }
    private fun sample(now:Long):WorldPoint? {
        val anchored=contact.anchored
        val aim=contact.project(touchOffset,mx,my,cameraX,cameraY,unit)
        if(aim==null){direct=false;memory.clear();pinned=false;return null}
        if(anchored && pinned)return aim
        pinned=true
        memory.pin(aim,now)
        lastTouch=now
        return aim
    }
    /** Android can deliver a world drag entirely between MOVE callbacks.
     * Preserve the tap slop history, but project only the newest position. */
    private fun steerOwner(e:MotionEvent,now:Long) {
        val owner=contact.owner
        if(owner<0)return
        val p=e.findPointerIndex(owner)
        if(p<0)return
        for(h in 0 until e.historySize)
            contact.move(owner,e.getHistoricalX(p,h),e.getHistoricalY(p,h),unit)
        contact.move(owner,e.getX(p),e.getY(p),unit)
        sample(now)
    }
    fun touch(e:MotionEvent,top:Float,offset:Boolean,placing:Boolean):WorldPoint? {
        val i=e.actionIndex
        val id=e.getPointerId(i)
        val now=SystemClock.uptimeMillis()
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN,MotionEvent.ACTION_POINTER_DOWN -> {
                if(e.actionMasked==MotionEvent.ACTION_DOWN){contact.cancel();direct=false}
                if(e.getY(i)>=top) {
                    // A grip joining can carry a new world position too.
                    steerOwner(e,now)
                    return null
                }
                if(unit<=0f || dragging){
                    contact.reserve(id)
                    return null
                }
                if(!contact.down(id,e.getX(i),e.getY(i),now,steady && !inDuel,allowUse=fire && !held)){
                    direct=false;memory.clear();pinned=false;return null
                }
                unlock()
                touchOffset=if(lift==0){if(offset)1 else 0}else lift-1
                direct=true
                sample(now)
            }
            MotionEvent.ACTION_MOVE -> steerOwner(e,now)
            MotionEvent.ACTION_UP,MotionEvent.ACTION_POINTER_UP -> {
                if(id!=contact.owner)steerOwner(e,now)
                else if(e.flags and MotionEvent.FLAG_CANCELED!=0) {
                    // Palm rejection is per pointer. Retire only this aim,
                    // keeping other fingers and the pinch fence intact.
                    contact.retire();memory.clear();pinned=false;direct=false
                }
                val released=if(id==contact.owner){
                    contact.move(id,e.getX(i),e.getY(i),unit)
                    val point=sample(now)
                    // Start the movement-aim grace period at release, even
                    // after a stationary hold lasting several seconds.
                    if(pinned){memory.release(now);lastTouch=now}
                    direct=false
                    point
                } else null
                return if(contact.up(id,now,placing) && fire && pinned)released else null
            }
            MotionEvent.ACTION_CANCEL -> {
                contact.cancel()
                if(direct){memory.clear();pinned=false;direct=false}
            }
        }
        return null
    }
    /** R1 and E are deliberate even in Aim Only. A stick alone never
     * attacks, and a held trigger cannot migrate into a new world drag. */
    fun resolveLive(touch:MobileIntent,remote:ExternalAxes,hardwareUse:Boolean,buttonUse:Boolean,
                    x:Double,y:Double,road:WaterRoad?,cast:Boolean,seen:AimEncounter):MobileIntent {
        val base=remote.combine(touch,hardwareUse,buttonUse)
        val explicit=(hardwareUse || buttonUse && remote.aiming) && base.aimActive && !direct && !dragging
        return resolve(base,x,y,road,explicit,cast,seen,pad=remote.aiming && !touch.aimActive)
    }

    /** A lock supplies direction only. Rust evaluates timing, ammo, reach and walls. */
    fun resolve(base:MobileIntent,x:Double,y:Double,road:WaterRoad?,trigger:Boolean=false,cast:Boolean=false,
                seen:AimEncounter=encounter,pad:Boolean=false):MobileIntent {
        // WorldLane can see the next hunt before its first rendered frame.
        // Never reinterpret a held weapon as a pick or a new enemy strike.
        if(!seen.admits(encounter,road))return base.copy(mineRequested=false)
        val w=road?.wild
        val tracking=boss!=0 && !direct && !dragging && !base.aimActive && w!=null && w[11]==boss && w[14] in 1..3
        val now=SystemClock.uptimeMillis()
        // Final UP steers a release packet, never a new held action.
        val button=held && !finishing && !centered && fire && (dragging || now-pressed>=125)
        patrol?.aim(road,base,x,y,direct || dragging || cast,trigger || button)?.let { return it }
        val walking=movement && !direct && !dragging && !base.aimActive && !tracking &&
            (abs(base.moveAxis)>.1 || abs(base.moveVerticalAxis)>.1)
        val saved=memory.target(x,y,walking && !held,now)
        val follow=walking && saved==null
        val manual=direct || dragging
        val selected=when {
            tracking -> WorldPoint(w!![2]/16.0,w[3]/16.0)
            manual -> saved
            base.aimActive && !smart -> FloatingAim.lower(base,x,y)
            base.aimActive || follow -> null
            else -> saved
        }
        val target=if(cast) huntCastPoint(w,base.aimActive,selected) else selected
        val dx=target?.let { it.x-x } ?: if(follow)base.moveAxis else base.aimX
        val dy=target?.let { it.y-y } ?: if(follow)base.moveVerticalAxis else base.aimY
        val length=hypot(dx,dy)
        val active=target!=null || base.aimActive || follow || held || trigger
        if(!active)return base
        val ax=if(length>.0001)dx/length else 1.0
        val ay=if(length>.0001)dy/length else 0.0
        val use=trigger || button ||
            (direct && fire && contact.holdingUse(now)) || (!manual && fire && base.mineRequested)
        // Pad axes already passed Android's calibrated neutral zone.
        // Use magnitude for reach only. Direction stays precise at every
        // deflection, even for short melee, hooks and diagonal placements.
        val range=if(pad && !manual && base.aimActive) {
            val strength=(length*sensitivity/100.0).coerceIn(0.0,1.0)
            if(smart)ToolRay.MIN_RANGE+(ToolRay.MAX_RANGE-ToolRay.MIN_RANGE)*strength
            else (ToolRay.MAX_RANGE*strength).coerceAtLeast(.65)
        } else ToolRay.MAX_RANGE
        val cursor=target ?: WorldPoint(x+ax*range,y+ay*range)
        return base.copy(aimX=ax,aimY=ay,aimActive=true,mineRequested=use,point=cursor,
            smart=smart && !(pinned && target!=null && !tracking),locked=tracking,aimStick=FloatingAim.activeStick(base,manual),
            pickLane=when {
                !smart || tracking || direct -> ToolRay.PickLane.NONE
                target!=null -> memory.pickLane
                else -> base.pickLane
            })
    }
}

internal fun AureliaCursor.draw(b:LumenQuadBatch,input:MobileIntent,cx:Double,cy:Double,
    mx:Float,my:Float,u:Float,mode:Tile,cellX:Int?,cellY:Int?,valid:Boolean,tick:Long,weapon:Boolean=false,still:Boolean=false) {
    val point=input.point
    if(u<=0f)return
    val x=cellX ?: point?.column
    val y=cellY ?: point?.row
    val local=grid==1 && x!=null && y!=null
    if(local || grid==2 || grid==3 && mode!=Tile.AIR || grid==4 && mode==Tile.AIR){
        val l=if(local)x!!-3 else floor(cx-mx/u).toInt()
        val t=if(local)y!!-3 else floor(cy-my/u).toInt()
        val r=if(local)x!!+4 else ceil(cx+mx/u).toInt()
        val d=if(local)y!!+4 else ceil(cy+my/u).toInt()
        if(r-l in 1..192 && d-t in 1..192 && b.canFitScene(r-l+d-t+2)){
            val color=(opacity*255/100 shl 24) or 0x9cdcd7
            val left=mx+(l-cx).toFloat()*u;val top=my+(t-cy).toFloat()*u
            for(i in l..r){
                val a=mx+(i-cx).toFloat()*u
                b.rect(a,top,a+1f,my+(d-cy).toFloat()*u,color)
            }
            for(j in t..d){
                val a=my+(j-cy).toFloat()*u
                b.rect(left,a,mx+(r-cx).toFloat()*u,a+1f,color)
            }
        }
    }
    if(point==null || x==null || y==null || !b.canFitScene(18))return
    val fade=if(input.locked || input.mineRequested || input.aimHeld || held || direct ||
        SystemClock.uptimeMillis()-lastTouch<1600)255 else 125
    // No pick candidate: a hollow guide, never a golden tile outline
    // suggesting a block behind an obstruction can be mined.
    if(input.smart && !input.locked && !weapon && mode==Tile.AIR && !valid) {
        val remaining=input.aimStick?.let {
            val strength=if(it.radius>0)(hypot(it.dx,it.dy)/it.radius).coerceIn(0.0,1.0) else 0.0
            (1-strength)*(ToolRay.MAX_RANGE-ToolRay.MIN_RANGE)
        } ?: 0.0
        val px=mx+(point.x-input.aimX*remaining-cx).toFloat()*u
        val py=my+(point.y-input.aimY*remaining-cy).toFloat()*u
        val side=maxOf(3f,u*.12f)
        val line=maxOf(1f,u*.035f)
        b.strokeRect(px-side-line,py-side-line,px+side+line,py+side+line,line*2,(fade shl 24) or 0x201629)
        b.strokeRect(px-side,py-side,px+side,py+side,line,(fade shl 24) or 0xb2cfde)
        return
    }
    val hue=(fade shl 24) or when {
        !valid && mode!=Tile.AIR -> 0xff796a
        input.smart || input.locked -> 0xffcb72
        else -> 0x72fbe0
    }
    val continuous=input.locked || weapon
    val sx=mx+((if(continuous)point.x else x+.5)-cx).toFloat()*u
    val sy=my+((if(continuous)point.y else y+.5)-cy).toFloat()*u
    val h=u*when {
        !input.locked -> .48f
        still -> .55f
        else -> .55f+.08f*sin((tick%48)*.131f)
    }
    val q=maxOf(1.2f,u*.043f)
    val ink=(fade shl 24) or 0x201629
    // Keep the whole bracket visible on snow, lamps and noon sky. Fall
    // back to the original silhouette before consuming the HUD reserve.
    val outlined=b.canFitScene(25)
    fun corners(t:Float,color:Int) {
        for(i in -1..1 step 2)for(j in -1..1 step 2){
            val a=sx+i*h;val d=sy+j*h
            val a1=sx+i*h*.51f;val d1=sy+j*h*.51f
            b.rect(minOf(a,a1)-t,d-t,maxOf(a,a1)+t,d+t,color)
            b.rect(a-t,minOf(d,d1),a+t,maxOf(d,d1),color)
        }
    }
    if(outlined)corners(q*1.65f,ink)
    corners(q,hue)
    val px=if(!weapon && input.smart && cellX!=null)sx else mx+(point.x-cx).toFloat()*u
    val py=if(!weapon && input.smart && cellY!=null)sy else my+(point.y-cy).toFloat()*u
    if(outlined)b.rect(px-q*1.9f,py-q*1.9f,px+q*1.9f,py+q*1.9f,ink)
    b.rect(px-q,py-q,px+q,py+q,hue)
    if(!valid && !input.smart && !weapon)for(i in -3..3){
        val a=sx+u*i*.09f;val d=sy-u*i*.09f
        b.rect(a-q,d-q,a+q,d+q,0xffed817b.toInt())
    }
}

/** A hollow mint ring and a broken line distinguish a possible latch from
 * the bright solid chain of an attached grapple. Scene budget <= 23 quads. */
internal fun GrapplePreview.drawGrapple(b:LumenQuadBatch,cx:Double,cy:Double,
    mx:Float,my:Float,u:Float,heroX:Double,heroY:Double) {
    if(u<=0f || !b.canFitScene(23))return
    val x=mx+(column+.5-cx).toFloat()*u
    val y=my+(row+.5-cy).toFloat()*u
    val dx=(heroX-column-.5).toFloat()*u
    val dy=(heroY-row-.5).toFloat()*u
    val n=(hypot(dx,dy)/u*1.5f).roundToInt().coerceIn(2,16)
    val dot=maxOf(1f,u*.047f)
    for(i in 1 until n){
        val px=x+dx*i/n
        val py=y+dy*i/n
        b.rect(px-dot,py-dot,px+dot,py+dot,0xac86fbe4.toInt())
    }
    val h=u*.25f
    b.strokeRect(x-h-dot,y-h-dot,x+h+dot,y+h+dot,2f*dot,0xdc241939.toInt())
    b.strokeRect(x-h,y-h,x+h,y+h,dot,0xff92ffe3.toInt())
}
