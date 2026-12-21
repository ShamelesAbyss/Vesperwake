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
    private var inMineMode=true
    private var preferences=ControlProfile()
    private var lastDensity=1f
    var intent=MobileIntent(); private set

    fun size(w:Int,h:Int,density:Float) {
        cancel()
        width=w.toFloat(); height=h.toFloat(); lastDensity=density
        if(w<2 || h<2) return
        val r=min(preferences.sizeDp*density,min(width*.14f,height*.17f)).coerceAtLeast(1f)
        val expanded=width>=600f*density
        thumbTop=preferences.top(expanded)/100.0
        reducer.configure(width.toDouble(),height.toDouble(),r.toDouble(),mirrored=preferences.mirrored,
            thumbTopFraction=thumbTop,thumbSideFraction=preferences.side(expanded)/100.0,
            deadZone=preferences.deadZonePercent/100.0,gain=preferences.sensitivity/100.0,fixed=preferences.fixed,
            dragAnywhere=preferences.dragAnywhere,aimSensitivity=preferences.aimSensitivity/100.0,
            smoothMovement=preferences.smoothMovement)
        publish()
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
    fun handle(event:MotionEvent):Boolean {
        if(width<2 || height<2) return false
        // A View can still receive pointer packets after an external layout or focus reset.
        // Consume that old stream but only a new local ACTION_DOWN can own a stick again.
        if(event.actionMasked!=MotionEvent.ACTION_DOWN && !touchStreamOpen) return true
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
                if(!reducer.down(id,x,y) && (preferences.pinch || preferences.cameraPeek) && y<height*thumbTop) {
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
                if(event.actionMasked==MotionEvent.ACTION_UP) touchStreamOpen=false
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
    fun drawLumen(batch: LumenQuadBatch, atlas: LumenUiAtlas?, controls: MobileIntent) {
        val now = SystemClock.uptimeMillis()
        val crit = LumenQuadBatch.FLAG_CRITICAL
        // Always-visible left movement joystick at rest (moonlit brass + translucent ink-violet).
        val moveActive = controls.moveHeld
        val moveStick = controls.moveStick ?: reducer.restingMoveStick()
        if (moveStick != null) {
            val radius = moveStick.radius.toFloat()*1.16f
            val x = moveStick.originX.toFloat()
            val y = moveStick.originY.toFloat()
            val dx = (moveStick.dx * .70).toFloat()
            val dy = (moveStick.dy * .70).toFloat()
            val baseOpacity = if (moveActive) 1.0f else 0.72f
            val alpha = (255 * preferences.opacity / 100 * baseOpacity).toInt().coerceIn(0, 255)
            val ringAlpha = (alpha * (if (moveActive) 1.0f else 0.85f)).toInt().coerceIn(0, 255)
            val brass = 0xffd795
            val inkFill = ((alpha * (if (moveActive) 2 else 1) / 3) shl 24) or 0x1a122a
            disc(batch,x,y,radius,inkFill)
            val stroke = (radius * .045f).coerceAtLeast(2f)
            batch.strokeRect(x - radius * 0.86f, y - radius * 0.86f, x + radius * 0.86f, y + radius * 0.86f, stroke, (ringAlpha shl 24) or brass, crit)
            // Directional cardinal ticks so neutral & thumb axes stay legible at rest.
            val tick = (radius * 0.14f).coerceAtLeast(4f)
            val tickColor = ((ringAlpha * 3 / 4) shl 24) or brass
            batch.rect(x - radius * 0.78f, y - 1.5f, x - radius * 0.78f + tick, y + 1.5f, tickColor, crit)
            batch.rect(x + radius * 0.78f - tick, y - 1.5f, x + radius * 0.78f, y + 1.5f, tickColor, crit)
            batch.rect(x - 1.5f, y - radius * 0.78f, x + 1.5f, y - radius * 0.78f + tick, tickColor, crit)
            batch.rect(x - 1.5f, y + radius * 0.78f - tick, x + 1.5f, y + radius * 0.78f, tickColor, crit)
            // Thumb knob (returns to exact neutral center on release).
            val knobColor = (alpha shl 24) or (if (moveActive) 0xf3e6f5 else brass)
            disc(batch,x+dx,y+dy,.31f*radius,knobColor)
            if (!moveActive) {
                disc(batch,x,y,(.07f*radius).coerceAtLeast(2f),(ringAlpha shl 24) or 0x1a122a)
            }
            if (atlas != null) {
                val label = if (preferences.stickJump && moveActive) "MOVE/JUMP" else "MOVE"
                val th = (.21f * radius).coerceAtLeast(10f)
                val tw = atlas.measureWidth(label, th)
                batch.text(atlas, label, x - tw * 0.5f, y + .48f * radius, th, (alpha shl 24) or 0xf3e6f5, crit)
            }
        }
        // Right aim stick still renders while active or briefly fading out after release.
        val curAim = controls.aimStick
        val prevAim = fadeAim
        val aimStick: StickPose
        val aimOpacity: Float
        when {
            curAim != null -> { aimStick = curAim; aimOpacity = if(controls.aimHeld)1f else .72f }
            prevAim != null && now - aimReleased in 0..159 -> {
                aimStick = prevAim; aimOpacity = (160 - (now - aimReleased)) / 160f
            }
            else -> return
        }
        val radius = aimStick.radius.toFloat()*1.16f
        val x = aimStick.originX.toFloat()
        val y = aimStick.originY.toFloat()
        val dx = (aimStick.dx * .70).toFloat()
        val dy = (aimStick.dy * .70).toFloat()
        val alpha = (255 * preferences.opacity / 100 * aimOpacity).toInt().coerceIn(0, 255)
        disc(batch,x,y,radius,((alpha*2/3) shl 24) or 0x201831)
        val stroke = (radius * .038f).coerceAtLeast(2f)
        batch.strokeRect(x - radius * 0.85f, y - radius * 0.85f, x + radius * 0.85f, y + radius * 0.85f, stroke, (alpha shl 24) or 0xa9e7ce, crit)
        disc(batch,x+dx,y+dy,.31f*radius,(alpha shl 24) or 0xa9e7ce)
        if (atlas != null) {
            val label = if (inMineMode && preferences.autoMine) "MINE" else "AIM"
            val th = (.23f * radius).coerceAtLeast(10f)
            val tw = atlas.measureWidth(label, th)
            batch.text(atlas, label, x - tw * 0.5f, y + .48f * radius, th, (alpha shl 24) or 0xf3e6f5, crit)
        }
    }
    // Reserve the thumb itself along with the outline, even in dense terrain.
    private fun disc(batch:LumenQuadBatch,x:Float,y:Float,r:Float,color:Int) {
        val crit=LumenQuadBatch.FLAG_CRITICAL
        batch.rect(x-r,y-.7f*r,x+r,y+.7f*r,color,crit)
        batch.rect(x-.7f*r,y-r,x+.7f*r,y-.7f*r,color,crit)
        batch.rect(x-.7f*r,y+.7f*r,x+.7f*r,y+r,color,crit)
    }
}
