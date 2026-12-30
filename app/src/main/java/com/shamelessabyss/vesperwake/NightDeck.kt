// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.core.MobileIntent
import com.shamelessabyss.vesperwake.core.restore
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import android.widget.Button
import com.shamelessabyss.vesperwake.core.NightBox
import com.shamelessabyss.vesperwake.core.NightLayout
import com.shamelessabyss.vesperwake.core.nightLayout
import com.shamelessabyss.vesperwake.core.overlaps
import kotlin.math.ceil

/** The hand is a real control. Its caption is paint only. Try the player's
 * chosen edge first, then the opposite edge and the free sides. A full
 * bottom row can put the caption just outside the group on the same axis. */
internal fun NightLayout.handHint(w:Int,h:Int,prompt:Int,scene:FieldNoticeSpace,shaft:NightBox?):NightBox? {
    val hand=boxes.getOrNull(11) ?: return null
    val gap=maxOf(2,h/8)
    if(prompt !in 1..2 || w<=0 || h<=0 || hand.w<=0 || hand.h<=0 ||
        w>width-2*gap || h>height-2*gap || !scene.matches(this))return null
    val x=(hand.x+(hand.w-w)/2).coerceIn(gap,width-w-gap)
    val y=(hand.y+(hand.h-h)/2).coerceIn(gap,height-h-gap)
    val portrait=boxes[0]
    val life=portrait.copy(w=portrait.w+ceil(unit*3.65).toInt())
    fun free(l:Int,t:Int):NightBox? {
        // Notices occupy the upper two fifths. Leave the Hero clear too.
        if(l<gap || l+w>width-gap || t<height*2/5 || t+h>height-gap ||
            t<height*3/5 && l<width/2+unit && l+w>width/2-unit)return null
        val box=NightBox(l,t,w,h)
        if(life.overlaps(box) || shaft?.overlaps(box)==true || scene.blocks(box) ||
            boxes.any { it.w>0 && it.h>0 && it.overlaps(box) })return null
        return box
    }
    val above=hand.y-h-gap
    val below=hand.y+hand.h+gap
    free(x,if(prompt==2)above else below)?.let { return it }
    free(x,if(prompt==2)below else above)?.let { return it }
    free(hand.x+hand.w+gap,y)?.let { return it }
    free(hand.x-w-gap,y)?.let { return it }
    var column:NightBox?=null
    var row:NightBox?=null
    var distance=Int.MAX_VALUE
    for(i in 5 until boxes.size) {
        val b=boxes[i]
        if(b.w==0 || b.h==0)continue
        val top=b.y-gap-h
        // Keep the hand and label aligned through a crowded radial layout.
        if(top<hand.y && y-top<=5*unit && top>(column?.y ?: -1))free(x,top)?.let { column=it }
        val side=if(b.x<hand.x)b.x-w-gap else b.x+b.w+gap
        val dx=kotlin.math.abs(x-side)
        if(dx>=distance || dx>4*unit)continue
        // On a short landscape display the utility strip can wrap across
        // the bottom. Check the near edge of the row just above it.
        val spot=free(side,y) ?: free(side,b.y+(b.h-h)/2) ?: continue
        val delta=dx+kotlin.math.abs(y-spot.y)
        if(delta<distance && delta<=5*unit) {
            row=spot
            distance=delta
        }
    }
    return column ?: row
}

/** Local brackets teach a recipe without naming the unreached chapel.
 * Only a live HZN1 ride can change Jump to a brake. */
internal enum class ReliquaryCue(val label:String,val spoken:String) {
    NONE("",""),
    STONE("Stone · 2 out, 3 up","Stone sockets are two tiles either side of center, three above the floor."),
    LAMPS("Lumen · 2 out, 3 up","Lumen sockets are two tiles either side of center, three above the floor."),
    WEIGHTS("Stone on floor two","Set stone in the brackets on the second floor for the lift."),
    LIFT("Lift","Jump to rise in the clear shaft. Tap again to brake."),
    BRAKE("Brake","Tap Jump to brake, tap again to resume. Steer out to land."),
    GLIDE("Glide","Tap Jump again to glide with the nightjar."),
    FOLD("Fold","Tap Jump or press down to fold your wings."),
    SILK("Silk","Jump again now to catch the silk.");

    val button get()=this==LIFT || this==BRAKE || this==GLIDE || this==FOLD || this==SILK
    companion object {
        fun read(road:WaterRoad?,evading:Boolean):ReliquaryCue {
            val root=road?.roots ?: return NONE
            if(!road.expedition || road.session<=0 || root.dead || root.riding || root.crouched ||
                root.hooked || road.skyNotice || road.verb==11 || evading)return NONE
            when(road.nightjar?.action) {
                1->return GLIDE
                2->return FOLD
            }
            // Exactly the same LOOM word as VerticalGrip and the cap light.
            // The shelter alone gives no extra jump. Never latch the window.
            if(road.velvet?.silk==true)return SILK
            val marks=road.landmarks
            for(i in marks.indices) {
                val mark=marks[i]
                if(mark.slot!=1 || mark.archived)continue
                // Rust can publish the winding room before either payment
                // becomes public. Never infer a missing stone from a zero.
                if(mark.windingFloor!=null && !mark.counterweights)return STONE
                val survey=road.sites ?: return NONE
                if(!mark.known || survey.mask and 2==0)return NONE
                val room=survey.places.firstOrNull { it.code=='2' } ?: return NONE
                if(room.x!=mark.x || room.y<=mark.y)return NONE
                if(mark.lift && mark.restored && mark.counterweights && mark.bearing==0) {
                    if(mark.ascending)return BRAKE
                    if(mark.shaftRow>mark.y && mark.shaftRow<=room.y)return LIFT
                }
                if(survey.current!==room)return NONE
                return when {
                    !mark.restored -> LAMPS
                    !mark.counterweights -> WEIGHTS
                    else -> NONE
                }
            }
            return NONE
        }
    }
}

/** Local coordinates already exclude cutouts, the folding hinge and gesture insets.
 * Empty space is never clickable. Android splits each pointer between its actual
 * child and the Field underneath. LUMEN receives these same measured bounds. */
internal class NightDeck(context:Context,private val portrait:HeroPreview,private val tray:Hotbar,
    private val survey:Button,private val pack:Button,private val pause:Button,
    private val jump:Button,private val use:Button,private val guard:Button,
    private val hook:Button, private val mount:Button, private val ward:Button, private val interact:Button,
    private val tools:List<Button>,private val cursor:AureliaCursor,
    private val changed:(NightLayout)->Unit):ViewGroup(context) {
    private val density=resources.displayMetrics.density
    private val prefs=context.getSharedPreferences("night_hud",0)
    private var mirror=false
    private var key=""
    private var mappingKey=""
    private var hidden=0
    val upperBelt get()=deckBounds?.upper==true
    private var defaults:NightLayout?=null
    val notices=FieldNotices(this)
    override fun onDetachedFromWindow(){
        notices.flush()
        super.onDetachedFromWindow()
    }
    private val health=AureliaHud()
    private val dial=AureliaDial()
    private val staff=StarwellDial()
    private val weapons=intArrayOf(1,2,13,14,15,16,23,26,27,28)
    private var shownKit=-1
    private var opacity=100

    private var appearance=HudStyle.recommended
    fun appearance(activity:Activity)=hudStyleSheet(activity,this,prefs,key)
    fun editor(activity:Activity)=editAurelia(activity,this,prefs,mappingKey,checkNotNull(defaults),
        checkNotNull(deckBounds),opacity,hidden)
    private val stroke=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style=Paint.Style.STROKE
        strokeCap=Paint.Cap.ROUND
    }
    private var guardTime=0
    private var guardMax=48
    private var lightTime=0
    private var focus=-1
    private var spell=false
    private var counter=0
    private var bowWindow=false
    private var talon=0
    private var quillAngle=0f
    private var diveTip:String?=null
    private var feltDive=false
    private var hapticCues=false
    private var ember:EmberWindow?=null
    private var strikeAnnounced=false
    private var recovery=0
    private var recoveryMax=1
    private var dodgeState=EvadeState.HIDDEN
    private var dodgeLeft=0
    private var dodgeSide=0
    private var evading=false
    private var shaft=ReliquaryCue.NONE
    private var ledgeSide=0
    fun resetControls() {
        cancelPendingInputEvents()
        for(i in 0 until childCount)getChildAt(i).isPressed=false
        showJumpCue(ReliquaryCue.NONE)
        if(talon>0) {
            talon=0
            diveTip=null
            use.tooltipText=staff.label
            if(android.os.Build.VERSION.SDK_INT>=30)use.stateDescription=use.tooltipText
            invalidate()
        }
    }
    private fun showJumpCue(next:ReliquaryCue,ledge:Int=0) {
        val side=if(next==ReliquaryCue.FOLD)ledge else 0
        if(next==shaft && side==ledgeSide)return
        ledgeSide=side
        shaft=next
        val description=when(side) {
            -1->"Steer left onto the ledge. Tap Jump to fold."
            1->"Steer right onto the ledge. Tap Jump to fold."
            else->shaft.spoken
        }
        jump.tooltipText=if(shaft.button)description else "Jump"
        // Keep the action name stable for access switches. On API 26–29
        // AndroidX exposes this state in the accessibility node extras.
        ViewCompat.setStateDescription(jump,description.takeIf { shaft.button })
        if((side!=0 || next==ReliquaryCue.SILK) && hapticCues && jump.isShown && jump.isEnabled && jump.hasWindowFocus())
            jump.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        if(shaft!=ReliquaryCue.NONE && !shaft.button && appearance.prompt!=0)
            jump.announceForAccessibility(shaft.spoken)
        invalidate()
    }
    fun combat(road:WaterRoad?,resolve:Int,armed:Boolean=false,mode:Tile=Tile.AIR,lumen:Int=0,
               scene:LeviathanScene?=null,evade:EvadeState=EvadeState.HIDDEN,sight:MobileIntent?=null,
               liveCue:Boolean=true) {
        if(dial.update(sight,cursor,armed,tools))invalidate()
        tools[0].isActivated=cursor.smart
        tools[1].isActivated=cursor.fire
        tools[2].isActivated=cursor.locked
        // Selected means the weapon is drawn. Activated means an actual lock.
        // Both states survive mirroring and remapping of this same button.
        tools[2].isSelected=armed && !cursor.locked
        if(health.update(road,resolve))invalidate()
        val state=road?.scenery
        showJumpCue(if(liveCue)ReliquaryCue.read(road,scene?.evading==true) else ReliquaryCue.NONE,
            road?.nightjar?.ledge ?: 0)
        val worn=state?.worn ?: 0
        val casting=road?.duel==true
        val opening=road?.ember?.takeIf { casting }
        val cueChanged=opening?.cue!=ember?.cue || opening?.bonus!=ember?.bonus
        if(opening==null || opening.revision!=ember?.revision)strikeAnnounced=false
        if(opening?.action==true && !strikeAnnounced){
            strikeAnnounced=true
            use.announceForAccessibility("Strike now")
        }
        ember=opening
        val field=scene?.takeIf { armed && !casting && road?.roots?.dead==false }
        val swoop=if(liveCue && road?.expedition==true && road.session>0 && !casting)
            road.nightjar?.swoop(field,cursor.patrol,road.session) else null
        val window=swoop?.ticks ?: 0
        val angle=swoop?.rotation ?: 0f
        if(liveCue && road?.nightjar?.diving==false)feltDive=false
        if(swoop!=null && !feltDive) {
            feltDive=true
            if(hapticCues && use.isShown && use.isEnabled && use.hasWindowFocus())
                use.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        }
        val diveChanged=diveTip!=swoop?.spoken
        diveTip=swoop?.spoken
        if(talon!=window || quillAngle!=angle) {
            talon=window
            quillAngle=angle
            invalidate()
        }
        val remainingStep=if(evade==EvadeState.REST)field?.evadeRest ?: 0 else 0
        val stepSide=if(remainingStep>0)field?.evadeDirection ?: 0 else 0
        if(dodgeState!=evade || dodgeLeft!=remainingStep || dodgeSide!=stepSide) {
            dodgeState=evade
            dodgeLeft=remainingStep
            dodgeSide=stepSide
            evading=stepSide!=0 && field?.evading==true
            invalidate()
        }
        val left=field?.recovery ?: 0
        val answer=field?.riposte ?: 0
        val bow=answer>0 && Fletching.backdraw(worn)
        val bowChanged=bow!=bowWindow
        if(recovery!=left || counter!=answer || bowChanged) {
            bowWindow=bow
            if(left>recovery) recoveryMax=left
            if(counter==0 && answer>0) use.announceForAccessibility(
                if(worn.hasKit(1)) "Parried. Longpoint. Stand on dry ground and aim straight at the hunter."
                else if(bow) "Parried. Backdraw. Stand clear and shoot a hunter just beyond four tiles."
                else "Parried. Melee counter ready.")
            recovery=left
            counter=answer
            invalidate()
        }
        val action=when {
            casting || armed -> weapons.firstOrNull { worn.hasKit(it) } ?: 100
            mode.ordinal in 1..4 -> 100+mode.ordinal
            else -> 0
        }
        tray.combat(action,left,recoveryMax)
        val oldCharge=staff.caption
        if(staff.update(road,armed))invalidate()
        if(shownKit!=action || cueChanged || diveChanged || bowChanged || oldCharge!=staff.caption){
            shownKit=action
            use.background.level=action
            use.tooltipText=diveTip ?: if(bow) "Backdraw · Shoot from dry ground, beyond 4 and up to 9 tiles" else when(action) {
                0->"Use · Mine"
                in 101..104->"Use · Place "+mode.name.lowercase()
                else->if(opening==null)staff.label else "Attack · "+opening.instruction()
            }
            // Preserve the accessible action name and announce its mode separately.
            if(android.os.Build.VERSION.SDK_INT>=30) use.stateDescription=use.tooltipText
        }
        val remaining=state?.guardRest ?: 0
        val wardTicks=state?.ward ?: 0
        val energy=if(casting && state!=null && state.skillKind in 1..11) (state.focusWord and 255).coerceAtMost(120) else -1
        if(remaining!=guardTime || wardTicks!=lightTime || focus!=energy || spell!=casting) {
            guardTime=remaining
            guardMax=if(worn.hasKit(6))36 else 48
            lightTime=wardTicks
            focus=energy
            spell=casting
            invalidate()
        }
        val label=if(casting)state?.skillName ?: "Hunt skill" else "Hook"
        if(hook.contentDescription!=label){
            hook.contentDescription=label
            hook.tooltipText=label
        }
        hook.background.level=if(casting)state?.skillKind?.takeIf{it in 1..11} ?: 12 else 0
        hook.isActivated=if(casting)state?.skillReady==true else state?.hooked==true
        hook.alpha=opacity/100f*(if(casting && !hook.isActivated).58f else 1f)
        mount.isActivated=state?.riding==true
        ward.isActivated=(state?.ward ?: 0)>0
        guard.isActivated=(state?.guarding ?: 0)>0
        mount.alpha=opacity/100f*(if(state?.hasStag==true && !casting ||
            evade==EvadeState.READY || evade==EvadeState.REST)1f else .56f)
        ward.alpha=opacity/100f*(if(ward.isActivated || lumen>0)1f else .56f)
        guard.alpha=opacity/100f*(if(!guard.isActivated && (state?.guardRest ?: 0)>0).58f else 1f)
    }
    // Rings use measured child bounds, including mirrored, resized and
    // individually moved buttons. No touch layer and no animation clock.
    private var cue=""
    private val handIcon=Bitmap.createBitmap(checkNotNull(AureliaActionArt.pixels("Interact")),
        AureliaActionArt.SIZE,AureliaActionArt.SIZE,Bitmap.Config.ARGB_8888)
    private val handTarget=Rect()
    private var cueLayout:NightLayout?=null
    private var cueRevision=-1L
    private var cueArea:NightBox?=null
    private var shaftArea:NightBox?=null
    private var cueShaft:NightBox?=null
    private val cuePath=android.graphics.Path()
    private val caption=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        textAlign=Paint.Align.CENTER
        typeface=android.graphics.Typeface.create(android.graphics.Typeface.SERIF,android.graphics.Typeface.BOLD)
    }
    fun contextual(label:String){
        if(cue==label) {
            if(cue.isNotEmpty() && appearance.prompt!=0 && cueRevision!=notices.space.revision)invalidate()
            return
        }
        cue=label
        cueLayout=null
        interact.contentDescription=if(cue.isEmpty())"Interact" else "Interact · $label"
        interact.tooltipText=if(cue.isEmpty())"Hold for actions" else "$label · hold for actions"
        invalidate()
    }
    private fun drawCue(c:Canvas){
        if(appearance.prompt==0 || cue.isEmpty() || interact.visibility!=VISIBLE || interact.width==0)return
        val deck=deckBounds ?: return
        val d=density
        caption.textSize=minOf(13*d,interact.width*.24f)
        val space=notices.space
        val moved=cueRevision!=space.revision
        cueRevision=space.revision
        if(deck!==cueLayout || cueShaft!=shaftArea ||
            moved && (!space.matches(deck) || cueArea?.let(space::blocks)!=false)) {
            cueLayout=deck
            cueShaft=shaftArea
            val h=ceil(maxOf(20*d,caption.descent()-caption.ascent()+2*d)).toInt()
            val w=ceil(caption.measureText(cue)+12*d).toInt()+h
            cueArea=deck.handHint(w,h,appearance.prompt,space,shaftArea)
        }
        val box=cueArea ?: return
        val y=box.y+box.h*.5f
        val cx=box.x+(box.w+box.h)*.5f
        caption.color=0xe61c1832.toInt()
        caption.alpha=(appearance.promptAlpha*2.22f).toInt()
        val line=maxOf(1f,d*.8f)
        cuePath.fieldCut(box.x+line,box.y+line,box.x+box.w-line,box.y+box.h-line,3f*d)
        c.drawPath(cuePath,caption)
        caption.style=Paint.Style.STROKE
        caption.strokeWidth=line
        caption.color=0xffdbb77f.toInt()
        caption.alpha=(appearance.promptAlpha*1.85f).toInt()
        c.drawPath(cuePath,caption)
        caption.style=Paint.Style.FILL
        caption.color=0xffffdd9b.toInt()
        caption.alpha=(appearance.promptAlpha*2.55f).toInt()
        // Keep the action identifiable if the label had to clear a row.
        val inset=maxOf(1,box.h/10)
        handTarget.set(box.x+3*inset,box.y+inset,box.x+box.h+inset,box.y+box.h-inset)
        c.drawBitmap(handIcon,null,handTarget,caption)
        c.drawText(cue,cx,y-(caption.ascent()+caption.descent())*.5f,caption)
    }
    private fun shaftCue(c:Canvas) {
        shaftArea=null
        if(shaft==ReliquaryCue.NONE || jump.visibility!=VISIBLE)return
        val button=shaft.button
        val unit=minOf(jump.width,jump.height).toFloat()
        if(unit<=0f || !button && appearance.prompt==0)return
        val d=density
        caption.textSize=if(button)unit*.19f else 13*d
        val half=caption.measureText(shaft.label)*.5f+if(button)unit*.055f else 7*d
        val h=if(button)unit*.12f else 10*d
        val cx:Float
        val y:Float
        if(button) {
            // Both instructions fit inside the existing remappable control.
            cx=jump.left+jump.width*.5f
            y=jump.top+jump.height*.5f+unit*.211f
        } else {
            // Reserve the center beneath the playfield. Never hide another
            // control, world action or notice when a custom belt occupies it.
            val deck=deckBounds ?: return
            cx=width*.5f
            y=(if(deck.upper)height.toFloat() else tray.top.toFloat())-h-5*d
            val box=NightBox((cx-half).toInt()-1,(y-h).toInt()-1,(2*half).toInt()+3,(2*h).toInt()+3)
            if(box.x<0 || box.y<height*.6f || box.x+box.w>width || deck.boxes.any {it.overlaps(box)} ||
                !notices.space.matches(deck) || notices.space.blocks(box))return
            shaftArea=box
        }
        val alpha=if(button)jump.alpha else appearance.promptAlpha*.01f
        caption.color=0xff19152b.toInt()
        caption.alpha=(238*alpha).toInt()
        c.drawRoundRect(cx-half,y-h,cx+half,y+h,h*.52f,h*.52f,caption)
        caption.color=if(shaft==ReliquaryCue.BRAKE || shaft==ReliquaryCue.SILK)0xffffcf79.toInt() else 0xff9cffe0.toInt()
        caption.alpha=(255*alpha).toInt()
        c.drawText(shaft.label,cx,y-(caption.ascent()+caption.descent())*.5f,caption)
    }
    // The forked pennant sits inside the remapped jump rim. Its bearing is
    // independent of the hand operating the movement stick.
    private fun ledgeFlag(c:Canvas) {
        if(ledgeSide==0 || jump.visibility!=VISIBLE)return
        val size=minOf(jump.width,jump.height).toFloat()
        val x=jump.left+jump.width*.5f
        val y=jump.top+jump.height*.47f
        val step=ledgeSide*size
        for(pass in 0..1) {
            stroke.color=if(pass==0)0xff170f26.toInt() else 0xffffcc71.toInt()
            stroke.alpha=(255*jump.alpha).toInt()
            stroke.strokeWidth=maxOf(1f,size*if(pass==0).09f else .044f)
            for(s in -1..1 step 2) {
                c.drawLine(x+.305f*step,y+s*size*.122f,x+.41f*step,y,stroke)
                c.drawLine(x+.245f*step,y+s*size*.076f,x+.31f*step,y,stroke)
            }
        }
    }

    private fun rim(c:Canvas,v:Button,progress:Float=0f,ink:Int=0xff8bf8de.toInt()) {
        if(v.visibility!=VISIBLE || v.width<=0 || v.height<=0)return
        val x=v.left+v.width*.5f
        val y=v.top+v.height*.5f
        val unit=minOf(v.width,v.height).toFloat()
        fun arc(r:Float,from:Float,span:Float,width:Float,color:Int) {
            stroke.color=color
            stroke.alpha=(stroke.alpha*v.alpha).toInt()
            stroke.strokeWidth=maxOf(1f,width*unit)
            val d=r*unit
            c.drawArc(x-d,y-d,x+d,y+d,from,span,false,stroke)
        }
        // Keep an idle rim on dark caves even when the platform has
        // flattened the unpressed GradientDrawable's state list.
        arc(.443f,0f,360f,if(v===use).030f else .020f,
            if(v===use || v.isPressed)0xffffd075.toInt() else 0xffd8a767.toInt())
        // The two inset strokes sit inside the existing gold rim.
        arc(.407f,204f,128f,.016f,0x70fff3cd)
        arc(.405f,26f,128f,.022f,0x890d0925.toInt())
        if(progress>0f) {
            arc(.471f,0f,360f,.045f,0xed1d1026.toInt())
            arc(.471f,-90f,360f*progress.coerceAtMost(1f),.032f,ink)
        }
        if(v.isPressed || v.isFocused){
            arc(.366f,0f,360f,.027f,0xfffff1b8.toInt())
            for(i in 0..3)arc(.481f,i*90f-14f,28f,.03f,0xffffe6a2.toInt())
        }
    }
    /** Both wings invite a flick. Only Rust can light one direction or
     * start the recovery arc. Keep the art inside the remapped circle. */
    private fun saddleWing(c:Canvas,side:Int) {
        if(dodgeSide!=0 && dodgeSide!=side)return
        val unit=minOf(mount.width,mount.height).toFloat()
        if(unit<=0 || mount.visibility!=VISIBLE)return
        val y=mount.top+mount.height*.5f
        val x=mount.left+mount.width*.5f+side*.385f*unit
        val tail=x-side*unit*.083f
        val h=.095f*unit
        fun wing(color:Int,width:Float){
            stroke.color=color
            stroke.alpha=(stroke.alpha*mount.alpha).toInt()
            stroke.strokeWidth=maxOf(1f,width*unit)
            c.drawLine(tail,y-h,x,y,stroke)
            c.drawLine(tail,y+h,x,y,stroke)
        }
        wing(0xff152032.toInt(),.078f)
        wing(when {
            evading->0xfffff6d6.toInt()
            dodgeState==EvadeState.READY->0xff89ffdb.toInt()
            else->0xffd7a25d.toInt()
        },.039f)
    }
    override fun dispatchDraw(canvas:Canvas) {
        deckBounds?.let { health.draw(canvas,it);notices.draw(canvas,it) }
        super.dispatchDraw(canvas)
        rim(canvas,guard,guardTime.toFloat()/guardMax,if(guard.isActivated)0xff8bf8de.toInt() else 0xffffa76c.toInt())
        rim(canvas,ward,lightTime/600f,0xffecadff.toInt())
        rim(canvas,hook,if(spell)focus/120f else if(hook.isActivated)1f else 0f)
        rim(canvas,mount,if(mount.isActivated)1f else dodgeLeft/48f,
            if(mount.isActivated || evading)0xff8bf8de.toInt() else 0xffffbe6b.toInt())
        if(dodgeState==EvadeState.READY || dodgeSide!=0){
            saddleWing(canvas,-1);saddleWing(canvas,1)
        }
        rim(canvas,jump,if(shaft.button)1f else 0f,
            if(shaft==ReliquaryCue.BRAKE || shaft==ReliquaryCue.SILK)0xffffbf66.toInt() else 0xff8bf8de.toInt())
        shaftCue(canvas)
        ledgeFlag(canvas)
        // Gold drains to ready, mint drains to the end of a parry opening.
        // Keep recovery visible on the inner rim if both clocks are active.
        val opening=ember
        if(opening?.action==true) {
            // A closed or unreachable weak point never lights the weapon.
            rim(canvas,use,opening.progress,opening.cue.ink)
            if(opening.cue==EmberWindow.Cue.PRECISE && use.visibility==VISIBLE) {
                val x=use.left+use.width*.5f
                val y=use.top+use.height*.5f
                val r=minOf(use.width,use.height)*.367f
                stroke.color=opening.cue.ink
                stroke.alpha=(use.alpha*255).toInt()
                stroke.strokeWidth=maxOf(1f,r*.076f)
                for(i in 0..3)canvas.drawArc(x-r,y-r,x+r,y+r,i*90f-18f,36f,false,stroke)
            }
        } else if(counter>0) {
            rim(canvas,use,counter/90f,0xff7cffe3.toInt())
            if(bowWindow && use.visibility==VISIBLE) {
                // Two fletches just inside the button. Both the cooldown
                // and parry clocks stay visible at custom sizes.
                val d=minOf(use.width,use.height).toFloat()
                val x=use.left+use.width*.5f
                val y=use.top+use.height*.5f-d*.32f
                stroke.color=0xffb4ffe0.toInt()
                stroke.alpha=(use.alpha*255).toInt()
                stroke.strokeWidth=maxOf(1f,d*.026f)
                for(i in 0..1) {
                    val h=y+i*d*.05f
                    for(s in -1..1 step 2)canvas.drawLine(x+s*d*.072f,h+d*.03f,x,h,stroke)
                }
            }
            if(recovery>0 && use.visibility==VISIBLE) {
                val x=use.left+use.width*.5f
                val y=use.top+use.height*.5f
                val r=minOf(use.width,use.height)*.37f
                stroke.color=0xffffc675.toInt()
                stroke.alpha=(255*use.alpha).toInt()
                stroke.strokeWidth=maxOf(1f,r*.08f)
                canvas.drawArc(x-r,y-r,x+r,y+r,-90f,360f*recovery/recoveryMax,false,stroke)
            }
        } else if(talon>0) {
            rim(canvas,use,talon/18f,0xff97ecff.toInt())
            if(use.visibility==VISIBLE) {
                // Show the bearing from the hero, even on a mirrored deck.
                val d=minOf(use.width,use.height).toFloat()
                val x=use.left+use.width*.5f
                val cy=use.top+use.height*.5f
                val y=cy+d*.39f
                val save=canvas.save()
                canvas.rotate(quillAngle,x,cy)
                for(i in 0..1) {
                    stroke.color=if(i==0)0xff201431.toInt() else 0xffffc581.toInt()
                    stroke.alpha=(255*use.alpha).toInt()
                    stroke.strokeWidth=maxOf(1f,d*if(i==0).072f else .035f)
                    for(s in -1..1 step 2) {
                        canvas.drawLine(x,y,x+s*d*.136f,y-d*.105f,stroke)
                        canvas.drawLine(x+s*d*.097f,y-d*.052f,x+s*d*.166f,y-d*.067f,stroke)
                    }
                }
                canvas.restoreToCount(save)
            }
        } else rim(canvas,use,recovery.toFloat()/recoveryMax,0xffffc675.toInt())
        if(use.visibility==VISIBLE && staff.energy>=0 && counter==0) {
            staff.draw(canvas,use.left+use.width*.5f,use.top+use.height*.5f,
                minOf(use.width,use.height).toFloat(),use.alpha)
        }
        dial.draw(canvas,use)
        rim(canvas,interact)
        drawCue(canvas)
    }
    private var deckBounds:NightLayout?=null
    init {
        setMotionEventSplittingEnabled(true)
        importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
        for(v in listOf(portrait,tray,survey,pack,pause,jump,use,guard,hook,mount,ward,interact)+tools) addView(v)
    }
    fun update(mirrored:Boolean,haptics:Boolean=false) {
        mirror=mirrored
        hapticCues=haptics
        requestLayout()
    }
    fun refreshHero(identity:HeroIdentity?) {
        portrait.show(identity)
        portrait.contentDescription="Equipment · "+(identity?.name ?: "Surveyor")
    }
    override fun onMeasure(w:Int,h:Int) {
        val wide=MeasureSpec.getSize(w)>=600*density
        val suffix=if(wide)"wide" else "cover"
        val spec=nightLayout(MeasureSpec.getSize(w),MeasureSpec.getSize(h),density,
            prefs.getBoolean("lower_$suffix",false),mirror,prefs.getInt("scale_$suffix",100))
        cursor.pane(suffix)
        key="layout3_${cursor.profile}_${suffix}_${mirror}_${spec.upper}_${spec.width>spec.height}"
        appearance=HudStyle.read(prefs,key)
        val minimum=ceil(48*density).toInt()
        val regular=spec.restore(prefs.getString(key,null),minimum)
        val edge=appearance.sightline && spec.upper
        // A separate editor record makes opting out lossless, even after a
        // swap. Inherit the player's current mapping until an edit is saved.
        mappingKey=if(edge)key+"_edge" else key
        val base=if(edge)regular.dockBelt(mirror,minimum) else spec
        defaults=base
        val bounds=if(edge)base.restore(prefs.getString(mappingKey,null),minimum) else regular
        fun setting(suffix:String,fallback:Int):Int {
            val original=prefs.getInt(key+suffix,fallback)
            return if(edge)prefs.getInt(mappingKey+suffix,original) else original
        }
        opacity=setting("_opacity",100).coerceIn(35,100)
        hidden=setting("_hidden",0)
        deckBounds=bounds
        notices.style(appearance.noticeMs,appearance.noticeAlpha)
        val belt=bounds.boxes[1]
        val slots=if(edge)minOf(appearance.slots,belt.w/belt.h) else appearance.slots
        tray.configure(slots,appearance.size,appearance.belt,appearance.trim,appearance.tuck)
        for(i in 0 until childCount) {
            val box=bounds.boxes[i]
            if(i>=12)getChildAt(i).visibility=if(box.w==0 || hidden and (1 shl i)!=0) INVISIBLE else VISIBLE
            if(i>=2)getChildAt(i).alpha=(if(i in 2..3)appearance.maps else opacity)/100f
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(box.w,MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(box.h,MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(bounds.width,bounds.height)
    }
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
        val bounds=deckBounds ?: return
        for(i in 0 until childCount) {
            val box=bounds.boxes[i]
            getChildAt(i).layout(box.x,box.y,box.x+box.w,box.y+box.h)
        }
        this.changed(bounds)
    }
}
