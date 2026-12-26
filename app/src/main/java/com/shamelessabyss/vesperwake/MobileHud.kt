package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.os.SystemClock
import android.animation.ValueAnimator
import com.shamelessabyss.vesperwake.core.ControlProfile
import com.shamelessabyss.vesperwake.core.MobileInput
import com.shamelessabyss.vesperwake.core.MobileIntent
import com.shamelessabyss.vesperwake.core.StickPose
import kotlin.math.abs
import kotlin.math.min

/** Layout and rendering share the reducer's fixed origins and pointer ownership. */
internal class MobileHud(private val zoomChanged:(Float)->Unit,private val lookChanged:(Float,Float)->Unit) {
    private val reducer=MobileInput()
    private val brush=Paint(Paint.ANTI_ALIAS_FLAG)
    private val camera=IntArray(2){-1}
    private var upperX=0f; private var upperY=0f
    private var pinchStarted=false
    private var touchStreamOpen=false
    private var fadeMove:StickPose?=null; private var fadeAim:StickPose?=null
    private var moveReleased=0L; private var aimReleased=0L
    private var zoom=1f
    private var pinchStart=1f
    private var width=0f
    private var height=0f
    private var thumbTop=.58
    val cameraBoundary get()=(thumbTop*height).toFloat()
    private var inMineMode=true
    private var preferences=ControlProfile()
    @Volatile private var guide:StickPose?=null
    private var lastDensity=1f
    var intent=MobileIntent(); private set

    fun size(w:Int,h:Int,density:Float) {
        cancel()
        width=w.toFloat(); height=h.toFloat(); lastDensity=density
        guide=null
        if(w<2 || h<2) return
        val r=min(preferences.sizeDp*density,min(width*.14f,height*.17f)).coerceAtLeast(1f)
        val expanded=width>=600f*density
        thumbTop=preferences.top(expanded)/100.0
        reducer.configure(width.toDouble(),height.toDouble(),r.toDouble(),mirrored=preferences.mirrored,
            thumbTopFraction=thumbTop,thumbSideFraction=preferences.side(expanded)/100.0,
            deadZone=preferences.deadZonePercent/100.0,gain=preferences.sensitivity/100.0,fixed=preferences.fixed,
            dragAnywhere=preferences.dragAnywhere,aimSensitivity=preferences.aimSensitivity/100.0,
            smoothMovement=preferences.smoothMovement,followThumb=preferences.followThumb)
        if(!preferences.fixed && preferences.restingGuide)guide=reducer.restingMoveStick()
        // A new viewport or profile invalidates both old grip origins.
        // Only a real finger release should leave a fading thumb behind.
        publish(false)
    }
    fun profile(value:ControlProfile) {
        preferences=value.normalized()
        size(width.toInt(),height.toInt(),lastDensity)
    }
    fun mining(enabled:Boolean,rearm:Boolean=true) {
        if(enabled==inMineMode && !rearm) return
        reducer.armMining(false)
        inMineMode=enabled
        reducer.setMineHeld(false)
        publish()
    }
    /** A held stick keeps its direction across a targeting change. Automatic
     * use needs a new stroke even if both profiles support automatic use. */
    fun rearmAim():MobileIntent {
        mining(inMineMode)
        return intent
    }
    fun holdUse(held:Boolean) {
        reducer.setMineHeld(held && intent.aimActive)
        publish()
    }
    fun cancel() {
        camera.fill(-1); pinchStarted=false; touchStreamOpen=false
        reducer.cancel()
        fadeMove=null; fadeAim=null
        lookChanged(0f,0f)
        publish(false)
    }
    private fun publish(allowFade:Boolean=true) {
        reducer.armMining(inMineMode,automatic=preferences.autoMine)
        val before=intent; val after=reducer.snapshot()
        if(allowFade && !preferences.fixed && ValueAnimator.areAnimatorsEnabled()) {
            val now=SystemClock.uptimeMillis()
            if(before.moveStick!=null && after.moveStick==null) { fadeMove=before.moveStick; moveReleased=now }
            if(before.aimStick!=null && after.aimStick==null) { fadeAim=before.aimStick; aimReleased=now }
        }
        intent=after
    }
    val touchesReady get()=width>=2f && height>=2f
    /** The strip owns the first pointer. A later pointer can still take a grip. */
    fun beginStripStream() { cancel(); touchStreamOpen=true }
    fun accepts(event:MotionEvent)=touchStreamOpen || event.actionMasked==MotionEvent.ACTION_DOWN ||
        event.actionMasked==MotionEvent.ACTION_CANCEL
    fun handle(event:MotionEvent):Boolean {
        if(width<2 || height<2) return false
        // A View can still receive pointer packets after an external layout or focus reset.
        // Consume that old stream but only a new local ACTION_DOWN can own a stick again.
        if(!accepts(event)) return true
        // A pointer edge carries the latest coordinates of the other owners.
        // A stick can return to neutral on that packet with no following MOVE.
        if(event.actionMasked==MotionEvent.ACTION_POINTER_UP || event.actionMasked==MotionEvent.ACTION_POINTER_DOWN) {
            for(i in 0 until event.pointerCount)if(i!=event.actionIndex)
                reducer.move(event.getPointerId(i),event.getX(i).toDouble(),event.getY(i).toDouble())
        }
        when(event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if(event.actionMasked==MotionEvent.ACTION_DOWN) cancel()
                val i=event.actionIndex
                val id=event.getPointerId(i)
                val x=event.getX(i).toDouble(); val y=event.getY(i).toDouble()
                if(x<0.0 || x>=width || y<0.0 || y>=height) {
                    publish()
                    return event.actionMasked!=MotionEvent.ACTION_DOWN
                }
                if(event.actionMasked==MotionEvent.ACTION_DOWN) touchStreamOpen=true
                // Outside the two lower grip zones, a pinch must never start mining.
                // Ownership is fixed on down even if either thumb crosses a boundary.
                val cameraZone=(BuildConfig.NIGHTFALL || preferences.pinch || preferences.cameraPeek) && y<height*thumbTop
                if(BuildConfig.NIGHTFALL && cameraZone || !reducer.down(id,x,y) && cameraZone) {
                    val slot=camera.indexOfFirst { it<0 }
                    if(slot>=0 && reducer.downSpare(id,x,y)) {
                        camera[slot]=id
                        pinchStart=zoom
                        if(slot==0 && camera[1]<0) { upperX=x.toFloat(); upperY=y.toFloat() }
                        if(camera[0]>=0 && camera[1]>=0) { pinchStarted=true; lookChanged(0f,0f) }
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                for(i in 0 until event.pointerCount)
                    reducer.move(event.getPointerId(i),event.getX(i).toDouble(),event.getY(i).toDouble())
                if(camera[0]>=0 && camera[1]>=0 && preferences.pinch) {
                    val next=(pinchStart*reducer.snapshot().pinchScale).toFloat().coerceIn(.78f,1.60f)
                    if(abs(next-zoom)>=.02f) { zoom=next; zoomChanged(zoom) }
                } else if(preferences.cameraPeek && !pinchStarted && camera[0]>=0 && camera[1]<0) {
                    val i=event.findPointerIndex(camera[0])
                    if(i>=0) lookChanged(upperX-event.getX(i),upperY-event.getY(i))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val id=event.getPointerId(event.actionIndex)
                reducer.up(id)
                for(i in camera.indices) if(camera[i]==id) { camera[i]=-1; lookChanged(0f,0f) }
                if(camera[0]<0 && camera[1]<0) pinchStarted=false
                if(event.actionMasked==MotionEvent.ACTION_UP) {
                    touchStreamOpen=false
                    if(pinchStarted) pinchStart=zoom
                }
            }
            MotionEvent.ACTION_CANCEL -> { cancel(); return true }
        }
        publish()
        return true
    }
    fun draw(canvas:Canvas, controls:MobileIntent) {
        val now=SystemClock.uptimeMillis()
        fun grip(current:StickPose?,released:StickPose?,whenReleased:Long,label:String,color:Int) {
            if(current!=null) drawGrip(canvas,current,label,color,1f)
            else if(released!=null && now-whenReleased in 0..159)
                drawGrip(canvas,released,label,color,(160-(now-whenReleased))/160f)
        }
        val frame=canvas.save()
        canvas.clipRect(0f,0f,width,height)
        grip(controls.moveStick,fadeMove,moveReleased,if(preferences.stickJump) "MOVE/JUMP" else "MOVE",0xffd8bfeb.toInt())
        grip(controls.aimStick,fadeAim,aimReleased,if(inMineMode && preferences.autoMine) "MINE" else "AIM",0xffa9e7ce.toInt())
        canvas.restoreToCount(frame)
    }
    private fun drawGrip(canvas:Canvas,stick:StickPose,label:String,accent:Int,opacity:Float) {
        val radius=stick.radius.toFloat()
        val x=stick.originX.toFloat(); val y=stick.originY.toFloat()
        val dx=(stick.dx*.70).toFloat(); val dy=(stick.dy*.70).toFloat()
        val alpha=(255*preferences.opacity/100*opacity).toInt().coerceIn(0,255)
        brush.style=Paint.Style.FILL; brush.color=(alpha*2/3 shl 24) or 0x201831
        canvas.drawCircle(x,y,radius,brush)
        brush.style=Paint.Style.STROKE; brush.strokeWidth=(.038f*radius).coerceAtLeast(1f)
        brush.color=(alpha shl 24) or (accent and 0xffffff)
        canvas.drawCircle(x,y,radius-brush.strokeWidth,brush)
        brush.style=Paint.Style.FILL
        canvas.drawCircle(x+dx,y+dy,.23f*radius,brush)
        brush.color=(alpha shl 24) or 0xf3e6f5; brush.textSize=.23f*radius; brush.textAlign=Paint.Align.CENTER
        canvas.drawText(label,x,y+.67f*radius,brush)
    }
    /** Render permanent left movement stick + active aim stick through LUMEN Vulkan (shared layout & hit regions). */
    fun syncZoom(value:Float) { zoom=value; pinchStart=value }

    // The thumb graphic and the reducer share the same pose. Rings use disjoint
    // horizontal strips to avoid opacity buildup on low-end Vulkan devices.
    fun drawLumen(batch:LumenQuadBatch, controls:MobileIntent) {
        val now=SystemClock.uptimeMillis()
        fun grip(current:StickPose?,fading:StickPose?,released:Long,held:Boolean,accent:Int) {
            val age=now-released
            val movement=accent==0xffd795
            val recent=if(current==null && age in 0..179)fading else null
            // This hint is paint only. A floating grip still anchors to the
            // actual touch, including when a second finger already owns aim.
            val pose=current ?: recent ?: (if(movement)guide else null) ?: return
            val strength=when {
                held -> 1f
                recent!=null -> 1f-age/180f
                movement -> .48f
                else -> .27f
            }
            val a=(255*preferences.opacity/100*strength).toInt().coerceIn(0,255)
            val x=pose.originX.toFloat()
            val y=pose.originY.toFloat()
            val r=pose.radius.toFloat()
            val ink=LumenQuadBatch.FLAG_CRITICAL
            fun circle(x0:Float,y0:Float,radius:Float,color:Int,steps:Int) {
                val dy=radius*2/steps
                for(i in 0 until steps) {
                    val yy=(i+.5f)*dy-radius
                    val dx=kotlin.math.sqrt((radius*radius-yy*yy).coerceAtLeast(0f))
                    batch.rect(x0-dx,y0-radius+i*dy,x0+dx,y0-radius+(i+1)*dy,color,ink)
                }
            }
            circle(x,y,r,((a/2) shl 24) or 0x19112d,21)
            for(i in 0 until 24) {
                val arm=if(i%6==0) .12f else .034f
                val dx=unit[i*2]*r
                val dy=unit[i*2+1]*r
                val cx=x+dx*(1-arm*.5f)
                val cy=y+dy*(1-arm*.5f)
                val w=if(i%12==0) r*arm*.5f else r*.019f
                val h=if(i%12==6) r*arm*.5f else r*.019f
                batch.rect(cx-w,cy-h,cx+w,cy+h,(a shl 24) or accent,ink)
            }
            val kx=x+(pose.dx*.68).toFloat()
            val ky=y+(pose.dy*.68).toFloat()
            circle(kx,ky,r*.29f,(a shl 24) or accent,13)
            circle(kx,ky,r*.25f,(a shl 24) or 0x513b87,11)
            if(movement) {
                // Twin rising fletches and a single falling feather. A bright
                // rim means the configured stroke has crossed its threshold.
                val vertical=held && abs(pose.dy)>=abs(pose.dx)*.85
                fun chevron(direction:Int,row:Int,lit:Boolean,tint:Int) {
                    val color=(a shl 24) or (if(lit)0xfff7ce else tint)
                    for(i in -3..3) {
                        val xx=x+i*.057f*r
                        val yy=y+direction*r*(.85f-row*.12f-abs(i)*.044f)
                        batch.rect(xx-.031f*r,yy-.036f*r,xx+.031f*r,yy+.036f*r,color,ink)
                    }
                }
                if(preferences.stickJump) {
                    val up=vertical && -controls.moveVerticalAxis>=preferences.jumpThreshold/100.0
                    chevron(-1,0,up,0x85fbd9)
                    chevron(-1,1,up,0x85fbd9)
                }
                if(preferences.stickDown && BuildConfig.NIGHTFALL)
                    chevron(1,0,vertical && controls.moveVerticalAxis>=preferences.downThreshold/100.0,0xffbb81)
            }
        }
        grip(controls.moveStick,fadeMove,moveReleased,controls.moveHeld,0xffd795)
        grip(controls.aimStick,fadeAim,aimReleased,controls.aimHeld,0x8df7da)
    }
    private val unit=FloatArray(48) {
        val phase=it/2*Math.PI/12
        (if(it%2==0) Math.cos(phase) else Math.sin(phase)).toFloat()
    }
}
