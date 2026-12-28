// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import com.shamelessabyss.vesperwake.core.NightLayout
import com.shamelessabyss.vesperwake.core.record
import com.shamelessabyss.vesperwake.core.swapActions

/** Host JVM. HZN1 can disappear between the jump edge and the next row.
 * The remaining skyline is independent of the moving lift. */
internal object RidePageChecks {
    @JvmStatic fun main(args:Array<String>) {
        val window=HorizonWindow()
        val motor=8192 or 2048
        val page=IntArray(28).apply {
            this[0]=HorizonWindow.MAGIC
            this[1]=3;this[2]=2
            this[4]=211;this[5]=6;this[6]=301;this[7]=6
            this[24]=3;this[25]=1;this[26]=2
            this[27]=motor or 4096
        }
        var reads=0
        fun sample(tick:Long,row:Int=50,ground:Boolean=false,words:IntArray?=page)=
            window.sample(9,tick,301,2,3,ground,row) { out ->
                reads++
                words?.copyInto(out)
                words!=null
            }
        val riding=sample(1)
        check(riding.last().ascending && sample(1)===riding && reads==1)
        check(sample(2,words=IntArray(28)).single().slot==0)
        check(sample(2,words=null).single().slot==0)
        check(sample(2).last().ascending && reads==4)
        check(sample(3,row=5).single().slot==0) // A ride above the shaft is stale.
        page[27]=motor
        val idle=sample(4)
        check(idle.last().shaftRow==50 && !idle.last().ascending)
        check(sample(5,ground=true)===idle && reads==7)
        check(sample(6,ground=true)===idle && reads==7)
        check(sample(7,ground=true,row=6).last().shaftRow==Int.MIN_VALUE)
        val old=HorizonWindow()
        check(old.sample(2,1,0,0,0) { it.fill(0);true }.isEmpty())
        check(old.sample(2,8,0,0,0) { error("Legacy page probed twice") }.isEmpty())
        println("RIDE_PAGE_PASS  empty and failed reports, immediate retry, same-row landing, legacy cache")
    }
}

/** Host Android JVM, API 30+. Exercise the actual adapter, listeners and
 * measured deck. No gamepad hardware or running world is required. */
internal object RideInputChecks {
    @JvmStatic fun verify(context:Context) {
        check(gamepadDpad(InputDevice.SOURCE_DPAD or InputDevice.SOURCE_GAMEPAD))
        check(gamepadDpad(InputDevice.SOURCE_DPAD or InputDevice.SOURCE_JOYSTICK))
        check(!gamepadDpad(InputDevice.SOURCE_DPAD or InputDevice.SOURCE_KEYBOARD))
        var axes=ExternalAxes()
        val padJump=QueuedGamepadJump()
        val pad=ExternalControls(context,{ axes=it },{ error("Unexpected keyboard jump") },
            {},padJump::clear,padJump::offer,padJump::revoke)
        fun key(code:Int,repeat:Int=0) {
            check(pad.key(KeyEvent(1,1,KeyEvent.ACTION_DOWN,code,repeat,0,17,0,0,InputDevice.SOURCE_GAMEPAD)))
        }
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        check(axes.move==-1.0)
        pad.releaseHeld()
        axes=ExternalAxes() // Field clears its copy on the same reset.
        key(KeyEvent.KEYCODE_DPAD_LEFT,repeat=1)
        key(KeyEvent.KEYCODE_BUTTON_A)
        check(axes.move==0.0 && padJump.take() && !padJump.take())
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        check(axes.move==-1.0)
        pad.reset()
        check(axes.move==0.0)

        var edges=0
        fun button()=Button(context)
        val jump=button().apply {
            contentDescription="Jump"
            jumpOnContact({ true }) { edges++ }
        }
        val use=button()
        lateinit var layout:NightLayout
        val deck=NightDeck(context,HeroPreview(context,null,true),Hotbar(context,{},{ }),
            button(),button(),button(),jump,use,button(),button(),button(),button(),button(),
            List(5) { button() },AureliaCursor(context)) { layout=it }
        fun resize(w:Int) {
            deck.requestLayout()
            deck.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY))
            deck.layout(0,0,w,800)
        }
        val room=NightHeading("Honey Saint",'2',301,76,1)
        val panel=RootsPanel(0,IntArray(28).apply { this[0]=RootsPanel.QUERY;this[7]=100 },
            IntArray(0),IntArray(0))
        val site=HorizonMark(1,301,6,0,true,true,0,counterweights=true,lift=true,shaftRow=76)
        fun frame(rising:Boolean)=WaterRoad(IntArray(28).apply { this[27]=0x54524c31 },9,
            IntArray(28),panel,SiteSurvey(2,room,listOf(room)),landmarks=listOf(site.copy(ascending=rising)))
        fun pointer(action:Int,x:Float,y:Float) {
            val event=MotionEvent.obtain(1,1,action,x,y,0)
            try { check(deck.dispatchTouchEvent(event)) } finally { event.recycle() }
        }
        resize(480)
        val x=jump.left+jump.width/2f
        val y=jump.top+jump.height/2f
        deck.combat(frame(false),100)
        check(jump.stateDescription==ReliquaryCue.LIFT.spoken)
        pointer(MotionEvent.ACTION_DOWN,x,y)
        deck.combat(frame(true),100)
        check(jump.isPressed && jump.stateDescription==ReliquaryCue.BRAKE.spoken)
        pointer(MotionEvent.ACTION_UP,x,y)
        check(edges==1 && !jump.isPressed && jump.contentDescription=="Jump")
        pointer(MotionEvent.ACTION_DOWN,x,y)
        check(edges==2)
        val prefs=context.getSharedPreferences("night_hud",0)
        val key="layout3_0_cover_false_${layout.upper}_false"
        val previous=prefs.getString(key,null)
        val swapped=layout.swapActions(5,7)
        prefs.edit().putString(key,swapped.record()).apply()
        try {
            resize(480)
            check(layout==swapped && jump.left==swapped.boxes[5].x && !jump.isPressed)
            deck.resetControls()
            pointer(MotionEvent.ACTION_UP,x,y)
            check(edges==2 && jump.stateDescription==null && jump.tooltipText=="Jump")
            deck.combat(frame(true),100,liveCue=false)
            check(jump.stateDescription==null && jump.tooltipText=="Jump")
            deck.update(true)
            resize(720)
            check(jump.left<360)
            deck.combat(frame(true),100)
            check(jump.stateDescription==ReliquaryCue.BRAKE.spoken)
            pointer(MotionEvent.ACTION_DOWN,jump.left+jump.width/2f,jump.top+jump.height/2f)
            pointer(MotionEvent.ACTION_UP,jump.left+jump.width/2f,jump.top+jump.height/2f)
            check(edges==3)
            fun bird(pose:Int,side:Int=0)=WaterRoad(IntArray(28).apply { this[27]=0x54524c31 },9,
                IntArray(28),panel,nightjar=Nightjar.read(IntArray(28).apply {
                    this[0]=0x4e4a5231;this[1]=pose;this[4]=-1;this[6]=pose+1;this[9]=side;this[19]=side
                }))
            deck.combat(bird(0),100)
            check(jump.stateDescription==ReliquaryCue.GLIDE.spoken)
            pointer(MotionEvent.ACTION_DOWN,jump.left+jump.width/2f,jump.top+jump.height/2f)
            deck.combat(bird(1),100)
            check(jump.stateDescription==ReliquaryCue.FOLD.spoken && edges==4)
            for(side in listOf(-1,1)) {
                deck.combat(bird(1,side),100)
                val bearing=if(side<0)"left" else "right"
                check(jump.stateDescription.toString().startsWith("Steer $bearing") && edges==4)
                deck.combat(bird(1,side),100,liveCue=false)
                check(jump.stateDescription==null)
            }
            deck.combat(bird(1),100)
            check(jump.stateDescription==ReliquaryCue.FOLD.spoken && edges==4)
            deck.resetControls()
            pointer(MotionEvent.ACTION_UP,jump.left+jump.width/2f,jump.top+jump.height/2f)
            check(jump.stateDescription==null && edges==4)
            val wing=IntArray(28).apply {
                this[0]=0x4e4a5231;this[1]=4;this[4]=-1;this[6]=1;this[11]=1;this[15]=-1;this[16]=1;this[17]=18
            }
            val signal=checkNotNull(Nightjar.read(wing))
            val wild=IntArray(28).apply { this[0]=0x574c4431 }
            val dive=WaterRoad(IntArray(28).apply { this[27]=0x54524c31 },9,wild,panel,nightjar=signal)
            fun hunter(state:Int=7,y:Int=80,kind:Int=5,clock:Int=0)=LeviathanScene.decode(
                intArrayOf(0x4c455631,0,0,1,0,clock,0,0,(state shl 16) or kind,48,y,30),12,wild)
            val cue=checkNotNull(signal.swoop(hunter()))
            check(cue.ticks==18 && cue.rotation in -22f..-20f)
            check(cue.spoken.endsWith("down and right"))
            val pair=checkNotNull(LeviathanScene.decode(intArrayOf(0x4c455631,0,0,2,0,0,0,0,
                (7 shl 16) or 5,90,48,30,(7 shl 16) or 7,-48, -34,30),16,wild))
            val track=checkNotNull(PatrolLock.select(dive,pair,11,0.0,-.72,8.0,8.0,null,null){_,_->true})
            check(track.point.x<0 && signal.swoop(pair,track,9)==null)
            val twin=checkNotNull(Nightjar.read(wing.copyOf().apply { this[16]=3;this[18]=7 }))
            check(twin.swoop(pair,track,8)==null && twin.swoop(hunter(),track,9)==null)
            val aimed=checkNotNull(twin.swoop(pair,track,9))
            check(aimed.ticks==7 && aimed.spoken.endsWith("left, just below level"))
            check(twin.swoop(pair)?.spoken?.endsWith("down and right")==true)
            val late=checkNotNull(Nightjar.read(wing.copyOf().apply { this[17]=2 }))
            check(late.swoop(hunter())?.ticks==2)
            check(Nightjar.read(wing.copyOf().apply { this[17]=0 })==null)
            for(mask in listOf(0,2)) {
                val blocked=checkNotNull(Nightjar.read(wing.copyOf().apply { this[16]=mask; this[17]=0; this[18]=if(mask==2)6 else 0 }))
                check(blocked.swoop(hunter())==null)
            }
            check(Nightjar.read(wing.copyOf().apply { this[16]=4 })==null)
            for(absent in listOf(null,hunter(9),hunter(y= -80),hunter(kind=6),
                hunter(clock=1 shl 16),hunter(clock=8 shl 8)))check(signal.swoop(absent)==null)
            wing[12]=17
            check(Nightjar.read(wing)?.swoop(hunter())?.ticks==1)
            deck.combat(dive,100,true,scene=hunter())
            check(use.stateDescription==cue.spoken)
            deck.combat(dive,100,true,scene=hunter(),liveCue=false)
            check(!use.stateDescription.toString().startsWith("Swoop"))
            deck.combat(dive,100,true,scene=hunter())
            deck.resetControls()
            check(!use.stateDescription.toString().startsWith("Swoop"))
        } finally { prefs.edit().putString(key,previous).apply() }
        println("RIDE_INPUT_PASS  left D-pad, single Jump edge, Brake, Glide, Fold, swap, resize and mirror")
    }
}
