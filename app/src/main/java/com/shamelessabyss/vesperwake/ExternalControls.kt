package com.shamelessabyss.vesperwake

import android.content.Context
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.shamelessabyss.vesperwake.core.CenteredAxis
import com.shamelessabyss.vesperwake.core.ControlProfile
import com.shamelessabyss.vesperwake.core.MobileIntent
import com.shamelessabyss.vesperwake.core.spaceUsesNativePath
import kotlin.math.abs
import kotlin.math.hypot

internal data class ExternalAxes(val move:Double=0.0,val aimX:Double=0.0,val aimY:Double=0.0,
                                val down:Double=0.0) {
    val aiming get()=aimX!=0.0 || aimY!=0.0

    /** The lower thumb wins over a connected controller. A parked fixed
     * grip is just a drawing pose and cannot shorten the right stick. */
    fun combine(touch:MobileIntent,hardwareUse:Boolean,buttonUse:Boolean):MobileIntent {
        val active=touch.aimActive || aiming
        return touch.copy(moveAxis=if(touch.moveAxis!=0.0) touch.moveAxis else move,
            aimX=if(touch.aimActive)touch.aimX else aimX,
            aimY=if(touch.aimActive)touch.aimY else aimY,
            aimActive=active,aimHeld=touch.aimHeld || aiming,
            mineRequested=active && (touch.mineRequested || hardwareUse || buttonUse && aiming),
            aimStick=if(touch.aimActive) touch.aimStick else null)
    }
}

/** Sample movement Down once per world step, independently of aim.
 * Rust owns the actual edge and landing rules. */
internal class ExternalDown {
    private var held=false
    private var suppressed=false

    fun reset() { held=false; suppressed=false }

    fun sample(axes:ExternalAxes,profile:ControlProfile,interrupted:Boolean):Boolean {
        // Match the touch grip's 12-point release margin. Start only when
        // Down is at least as strong as sideways movement, including a
        // digital diagonal. Keep small stick tremors from making new edges.
        val threshold=(profile.downThreshold - (if(held) 12 else 0))/100.0
        val side=abs(axes.move)*(if(held) .70 else 1.0)
        held=profile.stickDown && axes.down in threshold..1.0 && axes.down>=side
        // Jump suppresses Down for one step in Rust. Require a real release
        // before a held direction can become a dive on the following step.
        suppressed=held && (suppressed || interrupted)
        return held && !suppressed
    }
}

/** Keep controller axes paired even if one trigger shares a stick code. */
internal inline fun rightStickX(centered:(Int)->Boolean):Int = when {
    centered(MotionEvent.AXIS_RX) && centered(MotionEvent.AXIS_RY) -> MotionEvent.AXIS_RX
    centered(MotionEvent.AXIS_Z) && centered(MotionEvent.AXIS_RZ) -> MotionEvent.AXIS_Z
    else -> -1
}

/** Shared Android adapter boundary: MotionEvent and MotionRange both supply Floats. */
internal fun normalizeReportedAxis(raw:Float, minimum:Float, maximum:Float, flat:Float):Double {
    if(minimum>=-.1f || maximum<=.1f) return 0.0
    return CenteredAxis.normalize(raw.toDouble(),minimum.toDouble(),maximum.toDouble(),flat.toDouble())
}

// A digital-only gamepad may report its directional keys as SOURCE_DPAD
// without advertising a joystick. Leave standalone navigation keys to Android.
internal fun gamepadDpad(sources:Int)=
    sources and InputDevice.SOURCE_JOYSTICK==InputDevice.SOURCE_JOYSTICK ||
        sources and InputDevice.SOURCE_GAMEPAD==InputDevice.SOURCE_GAMEPAD

/** Android input events only. No BLE discovery, permission, device identity storage, or network. */
internal class ExternalControls(context:Context,private val update:(ExternalAxes)->Unit,
    private val jump:()->Unit,private val use:(Boolean)->Unit,private val clear:()->Unit,
    private val padJump:(Int)->Unit,private val revokePadJump:(Int)->Unit,
    private val allowDown:Boolean=false) {
    private val manager=context.getSystemService(InputManager::class.java)
    private val handler=Handler(Looper.getMainLooper())
    private var owner:Int?=null
    private var joystick=ExternalAxes()
    private val analogLease=ExternalAnalogLease()
    private var pad=0
    private var keyboard:Int?=null
    private var keys=0
    private val spaceJumpBit=1 shl 7
    private val keyboardDownBit=1 shl 8
    private val padDownBit=1 shl 4
    private val listener=object:InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(id:Int)=Unit
        override fun onInputDeviceChanged(id:Int)=onDeviceLost(id,removed=false)
        override fun onInputDeviceRemoved(id:Int)=onDeviceLost(id,removed=true)
    }
    // Revocation happens even if the A key-up already released ownership before this callback.
    internal fun onDeviceLost(id:Int,removed:Boolean) {
        revokePadJump(id)
        val prior=using()
        if(removed) analogLease.forget(id)
        if(owner==id) {
            if(!removed) analogLease.revoke(id,joystick)
            owner=null; joystick=ExternalAxes(); pad=0
        }
        if(keyboard==id) { keyboard=null; keys=0 }
        publish()
        if(prior && !using()) use(false)
    }
    fun start() { manager?.registerInputDeviceListener(listener,handler) }
    fun stop() { manager?.unregisterInputDeviceListener(listener); reset() }
    fun reset() {
        releaseHeld()
        clear(); publish()
    }
    // Field can revoke input on its own (resize, remap or a lost surface).
    // Drop the adapter's key masks too, without calling back into Field.
    fun releaseHeld() {
        if(owner==null && keyboard==null)return
        owner?.let { analogLease.revoke(it,joystick) }
        owner=null; joystick=ExternalAxes(); pad=0; keys=0; keyboard=null
    }
    private fun using()=(pad and 4)!=0 || (keys and 64)!=0
    private fun axis(e:MotionEvent,device:InputDevice,code:Int):Double {
        val range=device.getMotionRange(code,e.source) ?: return 0.0
        return normalizeReportedAxis(e.getAxisValue(code),range.min,range.max,range.flat)
    }
    fun motion(e:MotionEvent):Boolean {
        if(e.actionMasked!=MotionEvent.ACTION_MOVE || !e.isFromSource(InputDevice.SOURCE_JOYSTICK)) return false
        val device=e.device ?: return false
        val x=axis(e,device,MotionEvent.AXIS_X).takeUnless{it==0.0} ?: axis(e,device,MotionEvent.AXIS_HAT_X)
        val down=if(allowDown)maxOf(0.0,axis(e,device,MotionEvent.AXIS_Y),
            axis(e,device,MotionEvent.AXIS_HAT_Y)) else 0.0
        val zx=rightStickX { code ->
            device.getMotionRange(code,e.source)?.let { it.min<-.1f && it.max>.1f }==true
        }
        val zy=if(zx==MotionEvent.AXIS_RX) MotionEvent.AXIS_RY else MotionEvent.AXIS_RZ
        var aimX=if(zx>=0) axis(e,device,zx) else 0.0
        var aimY=if(zx>=0) axis(e,device,zy) else 0.0
        val mag=hypot(aimX,aimY)
        if(mag>1.0) { aimX/=mag; aimY/=mag }
        onJoystickPacket(device.id,ExternalAxes(x,aimX,aimY,down))
        return true
    }
    /** Normalized packet boundary; buttons remain on their own key path. */
    internal fun onJoystickPacket(deviceId:Int,axes:ExternalAxes) {
        if(!analogLease.accept(deviceId,axes) || (owner!=null && owner!=deviceId)) return
        joystick=axes
        if(joystick!=ExternalAxes()) owner=deviceId else if(pad==0) owner=null
        publish()
    }
    fun key(e:KeyEvent,buttonFocused:Boolean=false):Boolean {
        if(e.action!=KeyEvent.ACTION_DOWN && e.action!=KeyEvent.ACTION_UP) return false
        val down=e.action==KeyEvent.ACTION_DOWN && !e.isCanceled
        val devicePad=e.isFromSource(InputDevice.SOURCE_GAMEPAD) || (e.isFromSource(InputDevice.SOURCE_DPAD) &&
            e.device?.sources?.let(::gamepadDpad)==true)
        val prior=using()
        var jumpNow=false
        if(devicePad) {
            val bit=when(e.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT->1; KeyEvent.KEYCODE_DPAD_RIGHT->2
                KeyEvent.KEYCODE_BUTTON_R1->4; KeyEvent.KEYCODE_BUTTON_A->8
                KeyEvent.KEYCODE_DPAD_DOWN->if(allowDown)padDownBit else return false
                else->return false
            }
            if(owner!=null && owner!=e.deviceId) return true
            if(!down && owner==null) return true
            // A repeat can continue an owned key, but cannot relatch one cleared by a transition.
            if(down && e.repeatCount>0 && (pad and bit)==0) return true
            if(down) owner=e.deviceId
            jumpNow=bit==8 && down && (pad and bit)==0 && e.repeatCount==0
            pad=if(down) pad or bit else pad and bit.inv()
            if(pad==0 && joystick==ExternalAxes()) owner=null
        } else {
            if(e.keyCode==KeyEvent.KEYCODE_SPACE &&
                spaceUsesNativePath(buttonFocused,down,keyboard==e.deviceId && keys and spaceJumpBit!=0)) return false
            val bit=when(e.keyCode) {
                KeyEvent.KEYCODE_A->1; KeyEvent.KEYCODE_D->2; KeyEvent.KEYCODE_J->4; KeyEvent.KEYCODE_L->8
                KeyEvent.KEYCODE_I->16; KeyEvent.KEYCODE_K->32; KeyEvent.KEYCODE_E->64
                KeyEvent.KEYCODE_S->if(allowDown)keyboardDownBit else return false
                KeyEvent.KEYCODE_SPACE->spaceJumpBit; else->return false
            }
            if(keyboard!=null && keyboard!=e.deviceId) return true
            if(!down && keyboard==null) return false
            if(down && e.repeatCount>0 && (keys and bit)==0) return true
            if(down) keyboard=e.deviceId
            jumpNow=bit==spaceJumpBit && down && (keys and bit)==0 && e.repeatCount==0
            keys=if(down) keys or bit else keys and bit.inv()
            if(keys==0) keyboard=null
        }
        publish()
        if(prior!=using()) use(using())
        if(jumpNow) { if(devicePad) padJump(e.deviceId) else jump() }
        return true
    }
    private fun side(bits:Int,left:Int,right:Int)=((if(bits and right!=0)1 else 0)-(if(bits and left!=0)1 else 0)).toDouble()
    private fun publish() {
        val keyX=side(keys,1,2); val padX=side(pad,1,2)
        var x=side(keys,4,8); var y=side(keys,16,32)
        if(x==0.0 && y==0.0) { x=joystick.aimX; y=joystick.aimY }
        val mag=hypot(x,y)
        if(mag>1.0) { x/=mag; y/=mag }
        val down=if(keys and keyboardDownBit!=0 || pad and padDownBit!=0)1.0 else joystick.down
        update(ExternalAxes(if(keyX!=0.0) keyX else if(padX!=0.0) padX else joystick.move,x,y,down))
    }
}
