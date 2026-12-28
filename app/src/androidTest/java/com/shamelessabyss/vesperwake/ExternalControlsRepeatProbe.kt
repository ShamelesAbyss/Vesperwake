package com.shamelessabyss.vesperwake

import android.app.Activity
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent

/** Real Android KeyEvent routing into the controller; no actual hardware claims. Main thread only. */
internal fun verifyExternalRepeatEvents(activity:Activity) {
    var axes=ExternalAxes()
    var startedUse=0
    var jumps=0
    var completedUse=0
    val padJump=QueuedGamepadJump()
    val controls=ExternalControls(activity,{ axes=it },{ jumps++ },{ held->if(held) startedUse++ else completedUse++ },
        { padJump.clear() },padJump::offer,padJump::revoke)
    fun packet(key:Int,source:Int,repeat:Int=0):KeyEvent {
        val now=SystemClock.uptimeMillis()
        return KeyEvent(now,now,KeyEvent.ACTION_DOWN,key,repeat,0,KeyCharacterMap.VIRTUAL_KEYBOARD,0,0,source)
    }
    val keyboard=InputDevice.SOURCE_KEYBOARD
    val pad=InputDevice.SOURCE_GAMEPAD
    fun up(code:Int):KeyEvent {
        val now=SystemClock.uptimeMillis()
        return KeyEvent(now,now,KeyEvent.ACTION_UP,code,0,0,KeyCharacterMap.VIRTUAL_KEYBOARD,0,0,keyboard)
    }
    check(controls.key(packet(KeyEvent.KEYCODE_D,keyboard)) && axes.move>0.0)
    check(!controls.key(packet(KeyEvent.KEYCODE_SPACE,keyboard),buttonFocused=true))
    check(!controls.key(up(KeyEvent.KEYCODE_SPACE),buttonFocused=true))
    check(jumps==0 && axes.move>0.0)
    check(controls.key(packet(KeyEvent.KEYCODE_SPACE,keyboard)) && jumps==1)
    check(controls.key(packet(KeyEvent.KEYCODE_SPACE,keyboard,repeat=1),buttonFocused=true))
    check(controls.key(up(KeyEvent.KEYCODE_SPACE),buttonFocused=true) && jumps==1 && axes.move>0.0)
    check(controls.key(up(KeyEvent.KEYCODE_D)) && axes==ExternalAxes())
    jumps=0

    check(controls.key(packet(KeyEvent.KEYCODE_D,keyboard)) && axes.move>0.0)
    check(controls.key(packet(KeyEvent.KEYCODE_J,keyboard)) && axes.aiming)
    check(controls.key(packet(KeyEvent.KEYCODE_E,keyboard)) && startedUse==1)
    controls.reset()
    for(key in listOf(KeyEvent.KEYCODE_D,KeyEvent.KEYCODE_J,KeyEvent.KEYCODE_E,KeyEvent.KEYCODE_SPACE))
        check(controls.key(packet(key,keyboard,repeat=1)))
    check(axes==ExternalAxes() && startedUse==1 && jumps==0)
    check(controls.key(packet(KeyEvent.KEYCODE_J,keyboard)) && axes.aiming)
    check(controls.key(packet(KeyEvent.KEYCODE_E,keyboard)) && startedUse==2)
    controls.reset()

    check(controls.key(packet(KeyEvent.KEYCODE_DPAD_RIGHT,pad)) && axes.move>0.0)
    check(controls.key(packet(KeyEvent.KEYCODE_BUTTON_R1,pad)) && startedUse==3)
    controls.reset()
    for(key in listOf(KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_BUTTON_R1,KeyEvent.KEYCODE_BUTTON_A))
        check(controls.key(packet(key,pad,repeat=1)))
    check(axes==ExternalAxes() && startedUse==3 && jumps==0)
    check(controls.key(packet(KeyEvent.KEYCODE_DPAD_RIGHT,pad)) && axes.move>0.0)
    check(controls.key(packet(KeyEvent.KEYCODE_BUTTON_R1,pad)) && startedUse==4)
    check(controls.key(packet(KeyEvent.KEYCODE_BUTTON_A,pad)) && jumps==0 && padJump.take() && !padJump.take())
    controls.reset()
    val old=42
    val fresh=43
    val deflected=ExternalAxes(.8,-.6,.25)
    // Normalized adapter packets, not synthetic proof of a physical joystick.
    controls.onJoystickPacket(old,deflected)
    check(axes==deflected)
    controls.reset()
    controls.onJoystickPacket(old,deflected)
    controls.reset()
    controls.onJoystickPacket(old,deflected.copy(move=0.0))
    check(axes==ExternalAxes())
    controls.onJoystickPacket(fresh,deflected)
    check(axes==deflected)
    controls.onJoystickPacket(old,ExternalAxes())
    controls.onJoystickPacket(old,deflected.copy(move=-.9))
    check(axes==deflected)
    controls.onJoystickPacket(fresh,ExternalAxes())
    controls.onJoystickPacket(old,deflected)
    check(axes==deflected)
    controls.reset()

    val buttonPad=KeyCharacterMap.VIRTUAL_KEYBOARD
    controls.onJoystickPacket(buttonPad,deflected)
    controls.reset()
    val beforeUse=startedUse
    val beforeRelease=completedUse
    check(controls.key(packet(KeyEvent.KEYCODE_BUTTON_R1,pad)) && startedUse==beforeUse+1)
    controls.onJoystickPacket(buttonPad,deflected)
    check(axes==ExternalAxes())
    val now=SystemClock.uptimeMillis()
    val up=KeyEvent(now,now,KeyEvent.ACTION_UP,KeyEvent.KEYCODE_BUTTON_R1,0,0,buttonPad,0,0,pad)
    check(controls.key(up) && axes==ExternalAxes() && completedUse==beforeRelease+1)
    controls.onJoystickPacket(buttonPad,ExternalAxes())
    controls.onJoystickPacket(buttonPad,deflected)
    check(axes==deflected)
    controls.reset()

    val jumpPacket=packet(KeyEvent.KEYCODE_BUTTON_A,pad)
    check(controls.key(jumpPacket))
    // A release can clear analog ownership before Android reports that the device was removed.
    val jumpUp=KeyEvent(now,now,KeyEvent.ACTION_UP,KeyEvent.KEYCODE_BUTTON_A,0,0,buttonPad,0,0,pad)
    check(controls.key(jumpUp))
    controls.onDeviceLost(buttonPad,removed=true)
    check(!padJump.take())
    check(controls.key(jumpPacket))
    controls.onDeviceLost(fresh,removed=false)
    check(padJump.take() && !padJump.take())
    check(controls.key(jumpUp))
    check(controls.key(jumpPacket))
    check(controls.key(packet(KeyEvent.KEYCODE_SPACE,keyboard)))
    controls.onDeviceLost(buttonPad,removed=false)
    check(!padJump.take() && jumps==1) // keyboard and touch share separate direct path in Field.
    check(controls.key(jumpPacket))
    controls.reset()
    check(!padJump.take())

    // Outside Nightfall, leave both keys available for ordinary navigation.
    val s=packet(KeyEvent.KEYCODE_S,keyboard)
    val south=packet(KeyEvent.KEYCODE_DPAD_DOWN,pad)
    check(!controls.key(s) && !controls.key(south))
    val field=ExternalControls(activity,{ axes=it },{ error("Down jumped") },
        { error("Down used a tool") },padJump::clear,padJump::offer,padJump::revoke,allowDown=true)
    check(field.key(south) && axes==ExternalAxes(down=1.0))
    check(field.key(packet(KeyEvent.KEYCODE_DPAD_RIGHT,pad)) && axes==ExternalAxes(1.0,down=1.0))
    check(field.key(KeyEvent.changeAction(south,KeyEvent.ACTION_UP)) && axes==ExternalAxes(1.0))
    check(field.key(south))
    field.onDeviceLost(buttonPad,removed=false)
    check(field.key(packet(KeyEvent.KEYCODE_DPAD_DOWN,pad,repeat=1)) && axes==ExternalAxes())
    check(field.key(s) && axes==ExternalAxes(down=1.0))
    check(field.key(packet(KeyEvent.KEYCODE_K,keyboard)) && axes==ExternalAxes(aimY=1.0,down=1.0))
    check(field.key(KeyEvent.changeAction(s,KeyEvent.ACTION_UP)) && axes==ExternalAxes(aimY=1.0))
    field.reset()
    check(field.key(packet(KeyEvent.KEYCODE_S,keyboard,repeat=1)) && axes==ExternalAxes())
    val lowered=ExternalAxes(down=1.0)
    field.onJoystickPacket(fresh,lowered)
    check(axes==lowered)
    field.reset()
    field.onJoystickPacket(fresh,lowered)
    check(axes==ExternalAxes())
    field.onJoystickPacket(fresh,ExternalAxes())
    field.onJoystickPacket(fresh,lowered)
    check(axes==lowered)
    field.onDeviceLost(fresh,removed=true)
    check(axes==ExternalAxes() && !padJump.take())
}
