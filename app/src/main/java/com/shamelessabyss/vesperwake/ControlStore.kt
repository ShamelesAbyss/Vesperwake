package com.shamelessabyss.vesperwake

import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.view.View
import android.view.MotionEvent
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.shamelessabyss.vesperwake.core.ControlProfile
import com.shamelessabyss.vesperwake.core.MobileInput
import com.shamelessabyss.vesperwake.core.highVisibilityControls

/** UI preferences, never mixed with or allowed to overwrite a world save. */
internal class ControlStore(private val data:SharedPreferences) {
    constructor(context:Context):this(context.getSharedPreferences("vesper_controls_v1",Context.MODE_PRIVATE))
    fun read():ControlProfile = try { decode() } catch(_:ClassCastException) { ControlProfile() }
    private fun decode():ControlProfile {
        val defaults=ControlProfile()
        return ControlProfile(
            sizeDp=data.getInt("size",defaults.sizeDp),opacity=data.getInt("opacity",defaults.opacity),
            deadZonePercent=data.getInt("dead_zone",15),sensitivity=data.getInt("sensitivity",100),
            activationStart=data.getInt("activation_start",61),activationWidth=data.getInt("activation_width",42),
            followThumb=data.getBoolean("follow_thumb",defaults.followThumb),
            restingGuide=data.getBoolean("resting_guide",defaults.restingGuide),
            fixed=data.getBoolean("fixed",!BuildConfig.NIGHTFALL),mirrored=data.getBoolean("mirrored",false),
            dragAnywhere=data.getBoolean("drag_anywhere",!data.getBoolean("fixed",false)),
            aimSensitivity=data.getInt("aim_gain",100),smoothMovement=data.getBoolean("smooth_move",!data.contains("fixed")),
            wideStart=data.getInt("wide_start",0),wideWidth=data.getInt("wide_width",0),
            pinch=data.getBoolean("pinch",BuildConfig.NIGHTFALL || defaults.pinch),autoMine=data.getBoolean("auto_mine",defaults.autoMine),
            haptics=data.getBoolean("haptics",true),autoHop=data.getBoolean("auto_hop",false),
            immersive=data.getBoolean("immersive",BuildConfig.NIGHTFALL),compactLandscape=data.getBoolean("landscape",false),cameraPeek=data.getBoolean("camera_peek",false),
            stickDown=data.getBoolean("stick_down",true),downThreshold=data.getInt("down_threshold",65),
            jumpThreshold=data.getInt("jump_threshold",60), autoSwing=data.getBoolean("auto_swing",true),
            offsetCursor=data.getBoolean("cursor_offset",false),
            stickJump=data.getBoolean("stick_jump",defaults.stickJump),
            holdBuildAim=data.getBoolean("hold_build_aim",false),
            reduceWeatherMotion=data.getBoolean("reduce_weather_motion",false)
        ).normalized()
    }
    fun write(value:ControlProfile)=prepare(value).apply()
    fun prepare(value:ControlProfile):SharedPreferences.Editor {
        val v=value.normalized()
        return data.edit().putInt("size",v.sizeDp).putInt("opacity",v.opacity)
            .putInt("dead_zone",v.deadZonePercent).putInt("sensitivity",v.sensitivity)
            .putInt("activation_start",v.activationStart).putInt("activation_width",v.activationWidth)
            .putBoolean("fixed",v.fixed).putBoolean("mirrored",v.mirrored)
            .putBoolean("drag_anywhere",v.dragAnywhere).putInt("aim_gain",v.aimSensitivity)
            .putBoolean("smooth_move",v.smoothMovement).putBoolean("follow_thumb",v.followThumb)
            .putBoolean("resting_guide",v.restingGuide)
            .putInt("wide_start",v.wideStart).putInt("wide_width",v.wideWidth)
            .putBoolean("pinch",v.pinch).putBoolean("auto_mine",v.autoMine)
            .putBoolean("haptics",v.haptics).putBoolean("auto_hop",v.autoHop)
            .putBoolean("immersive",v.immersive).putBoolean("landscape",v.compactLandscape).putBoolean("camera_peek",v.cameraPeek)
            .putBoolean("stick_down",v.stickDown).putInt("down_threshold",v.downThreshold)
            .putInt("jump_threshold",v.jumpThreshold).putBoolean("auto_swing",v.autoSwing)
            .putBoolean("cursor_offset",v.offsetCursor).putBoolean("stick_jump",v.stickJump)
            .putBoolean("hold_build_aim",v.holdBuildAim)
            .putBoolean("reduce_weather_motion",v.reduceWeatherMotion)
    }
    /** A partial named preset must never silently manufacture legacy defaults. */
    fun preset():ControlProfile? {
        if(!fields.all(data::contains))return null
        return try { decode() } catch(_:ClassCastException) { null }
    }
    private companion object {
        val fields=listOf("size","opacity","dead_zone","sensitivity","activation_start","activation_width",
            "fixed","mirrored","drag_anywhere","aim_gain","smooth_move","follow_thumb","resting_guide",
            "wide_start","wide_width","pinch","auto_mine","haptics","auto_hop","immersive","landscape",
            "camera_peek","stick_down","down_threshold","jump_threshold","auto_swing","cursor_offset",
            "stick_jump","hold_build_aim","reduce_weather_motion")
    }
}

internal class ControlsEditor(context:Context,start:ControlProfile) {
    private var profile=start.normalized()
    private var refreshPreview:(()->Unit)?=null
    private var presets:ControlPresets?=null
    private var selectedRole=ControlRole.EXPLORE
    private var feedback=""
    private var suffix="cover"
    private var nextZoom=100
    private var nextScale=100
    private var nextLower=false
    private val night=context.getSharedPreferences("night_hud",0)
    private val density=context.resources.displayMetrics.density
    private fun dp(n:Int)=(n*density+.5f).toInt()
    private val group=LinearLayout(context).apply {
        orientation=LinearLayout.VERTICAL
        setPadding(dp(10),dp(6),dp(10),dp(12))
    }
    private val viewport=ScrollView(context).apply { addView(group) }
    val scroll:ScrollView get() {
        if(group.childCount==0)populate()
        return viewport
    }

    private fun heading(title:String)=TextView(group.context).apply {
        text=title
        FieldworkSkin.heading(this)
        setPadding(dp(4),dp(12),dp(4),dp(6))
        group.addView(this)
    }
    private fun snapshot()=ControlSnapshot(result(),nextZoom,nextScale,nextLower)
    private fun populate() {
        refreshPreview=null
        group.removeAllViews()
        val context=group.context
        val sections=linkedMapOf<String,View>()
        presets?.let { book ->
            val panel=ControlPresetPanel(context,book,selectedRole,suffix=="wide",feedback,::snapshot,
                { selectedRole=it },
                { slot,value ->
                    profile=value.profile
                    nextZoom=value.zoom
                    nextScale=value.scale
                    nextLower=value.lower
                    feedback="${slot.title} loaded. Apply to use these controls."
                    populate()
                    scroll.scrollTo(0,0)
                },{ section -> sections[section]?.let { scroll.scrollTo(0,it.top) } })
            group.addView(panel)
        }
        sections["Grips"]=heading("Movement & aim")
        val visibilityPreset=Button(group.context).apply {
            text="Load visibility preset"
            isAllCaps=false
            FieldworkSkin.craftButton(this)
        }
        group.addView(visibilityPreset)
        group.addView(TextView(group.context).apply {
            text="Larger, more opaque sticks where they fit, and less moving weather. Tap Apply to keep these settings."
        })
        group.addView(TextView(group.context).apply {
            text="Fixed grips stay in place. Drag on either side to move or aim. Turn off full-side drags to use only the rings."
        })
        val size=slider("Stick size",34,76,profile.sizeDp," dp"," density-independent pixels") { profile=profile.copy(sizeDp=it) }
        val opacity=slider("Stick opacity",35,100,profile.opacity,"%"," percent") { profile=profile.copy(opacity=it) }
        slider("Dead zone",5,50,profile.deadZonePercent,"%"," percent") { profile=profile.copy(deadZonePercent=it) }
        slider("Movement sensitivity",50,175,profile.sensitivity,"%"," percent") { profile=profile.copy(sensitivity=it) }
        slider("Aim sensitivity",50,175,profile.aimSensitivity,"%"," percent") { profile=profile.copy(aimSensitivity=it) }
        check("Ease into movement",profile.smoothMovement) { profile=profile.copy(smoothMovement=it) }
        val fixed=check("Fixed grips",profile.fixed) { profile=profile.copy(fixed=it) }
        val guide=check("Show floating stick at rest",profile.restingGuide) { profile=profile.copy(restingGuide=it) }
        val travel=check("Follow movement thumb on long drags",profile.followThumb) { profile=profile.copy(followThumb=it) }
        val extended=check("Full-side drags",profile.dragAnywhere) { profile=profile.copy(dragAnywhere=it) }
        check("Left-handed layout",profile.mirrored) { profile=profile.copy(mirrored=it) }
        sections["Layout"]=heading("Stick placement")
        var wide=suffix=="wide"
        val expanded=check("Edit wide layout (600 dp or wider)",wide) {}
        val top=slider("Fixed-stick top area",42,82,profile.activationStart,"% down"," percent from the top, in fixed mode") {
            profile=if(wide) profile.copy(wideStart=it) else profile.copy(activationStart=it)
        }
        val side=slider("Fixed-stick side area",18,48,profile.activationWidth,"% per side"," percent per side, in fixed mode") {
            profile=if(wide) profile.copy(wideWidth=it) else profile.copy(activationWidth=it)
        }
        val diagram=FrameLayout(context).apply {
            background=VesperSurface(context,VesperSurface.Kind.PORTRAIT)
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        fun ring(label:String,tint:Int)=TextView(context).apply {
            text=label
            textSize=11f
            gravity=android.view.Gravity.CENTER
            setTextColor(0xffffffff.toInt())
            background=android.graphics.drawable.GradientDrawable().apply {
                shape=android.graphics.drawable.GradientDrawable.OVAL
                setColor(0xff443451.toInt())
                setStroke((density*2).toInt().coerceAtLeast(1),tint)
            }
            diagram.addView(this,FrameLayout.LayoutParams(1,1))
        }
        val move=ring("M",0xffffd795.toInt())
        val aim=ring("A",0xffa9e7ce.toInt())
        val tip=TextView(context).apply { text="Drag a ring or use the sliders. M moves and A aims. Edges keep both rings on screen." }
        group.addView(tip)
        group.addView(diagram,LinearLayout.LayoutParams(-1,(154*density).toInt()))
        var undo:Pair<Int,Int>?=null
        val back=Button(context).apply {
            text="Undo drag"; isAllCaps=false; isEnabled=false
            FieldworkSkin.craftButton(this)
            group.addView(this)
        }
        refreshPreview={
            travel.isEnabled=!profile.fixed
            guide.isEnabled=!profile.fixed
            extended.isEnabled=profile.fixed
            diagram.visibility=if(profile.fixed)View.VISIBLE else View.GONE
            tip.visibility=diagram.visibility
            back.visibility=diagram.visibility
            back.isEnabled=undo!=null
            if(diagram.width>1 && diagram.height>1) {
                val w=diagram.width.toDouble()
                val h=diagram.height.toDouble()
                val preview=MobileInput()
                val radius=minOf(profile.sizeDp*w/(if(wide)840.0 else 390.0),w*.14,h*.17)
                preview.configure(w,h,radius,profile.mirrored,profile.top(wide)/100.0,
                    profile.side(wide)/100.0,fixed=true)
                val rest=preview.snapshot()
                val diameter=(2.32*radius).toInt().coerceAtLeast(1)
                fun show(icon:TextView,x:Double,y:Double) {
                    if(icon.layoutParams.width!=diameter) icon.layoutParams=FrameLayout.LayoutParams(diameter,diameter)
                    icon.x=x.toFloat()-diameter*.5f
                    icon.y=y.toFloat()-diameter*.5f
                    icon.alpha=profile.opacity*.01f
                }
                rest.moveStick?.let { show(move,it.originX,it.originY) }
                rest.aimStick?.let { show(aim,it.originX,it.originY) }
            }
        }
        diagram.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ -> refreshPreview?.invoke() }
        fun reflect() {
            top.progress=profile.top(wide)
            side.progress=profile.side(wide)
            refreshPreview?.invoke()
        }
        fun position(y:Int,x:Int){
            profile=if(wide)profile.copy(wideStart=y,wideWidth=x)
                else profile.copy(activationStart=y,activationWidth=x)
            reflect()
        }
        var locked=false
        var snap=true
        check("Lock stick positions",false) { locked=it; top.isEnabled=!it; side.isEnabled=!it }
        check("Snap to a 2% grid",true) { snap=it }
        fun step(value:Int)=if(snap) (value+1)/2*2 else value
        diagram.setOnTouchListener { view,event ->
            if(locked) return@setOnTouchListener true
            when(event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    undo=if(wide)profile.wideStart to profile.wideWidth
                        else profile.activationStart to profile.activationWidth
                    view.parent.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> if(event.pointerCount==1){
                    val sy=event.y/view.height
                    val sx=event.x/view.width
                    position(step(((sy-.27f)*100/.94f+.5f).toInt()).coerceIn(42,82),
                        step((minOf(sx,1-sx)*100/.46f+.5f).toInt()).coerceIn(18,48))
                }
                MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_UP -> {
                    view.parent.requestDisallowInterceptTouchEvent(false)
                    if(event.actionMasked==MotionEvent.ACTION_UP) view.performClick()
                    else undo?.let { undo=null; position(it.first,it.second) }
                }
            }
            true
        }
        back.setOnClickListener { undo?.let { undo=null; position(it.first,it.second) } }
        fixed.setOnCheckedChangeListener { _,on ->
            profile=profile.copy(fixed=on)
            refreshPreview?.invoke()
        }
        expanded.setOnCheckedChangeListener { _,enabled -> wide=enabled; undo=null; reflect() }
        reflect()
        group.addView(Button(context).apply {
            text="Reset stick position"
            isAllCaps=false
            FieldworkSkin.craftButton(this)
            setOnClickListener {
                undo=null
                profile=if(wide)profile.copy(wideStart=0,wideWidth=0)
                    else profile.copy(activationStart=61,activationWidth=42)
                reflect()
            }
        })
        sections["Actions"]=heading("Travel & combat")
        check("Pinch to zoom",profile.pinch) { profile=profile.copy(pinch=it) }
        check("Upper screen camera peek",profile.cameraPeek) { profile=profile.copy(cameraPeek=it) }
        check("Auto-mine with aim stick (off: aim only; hold Use to mine)",profile.autoMine) { profile=profile.copy(autoMine=it) }
        check("Upward move-stick jump (off: manual Jump button)",profile.stickJump) { profile=profile.copy(stickJump=it) }
        slider("Upward jump threshold",40,90,profile.jumpThreshold,"%"," percent") { profile=profile.copy(jumpThreshold=it) }
        if(BuildConfig.NIGHTFALL) {
            check("Down to crouch, drop through spans or lower the hook",profile.stickDown) { profile=profile.copy(stickDown=it) }
            slider("Downward threshold",40,90,profile.downThreshold,"%"," percent") { profile=profile.copy(downThreshold=it) }
        }
        check("Repeat attacks while held",profile.autoSwing) { profile=profile.copy(autoSwing=it) }
        check("Aim one tile above finger",profile.offsetCursor) { profile=profile.copy(offsetCursor=it) }
        check("Hold Tool to keep Earth or Stone aim for one Use",profile.holdBuildAim) { profile=profile.copy(holdBuildAim=it) }
        check("Single-step jump assist",profile.autoHop) { profile=profile.copy(autoHop=it) }
        sections["Display"]=heading("Comfort & display")
        check("Tactile feedback",profile.haptics) { profile=profile.copy(haptics=it) }
        val weatherMotion=check("Reduce weather motion",profile.reduceWeatherMotion) {
            if(profile.reduceWeatherMotion!=it) profile=profile.copy(reduceWeatherMotion=it)
        }
        group.addView(TextView(group.context).apply {
            text="Hides moving rain streaks and wet-lamp accents. Weather still affects the world."
        })
        check("Immersive system bars",profile.immersive) { profile=profile.copy(immersive=it) }
        check("Landscape on compact screens",profile.compactLandscape) { profile=profile.copy(compactLandscape=it) }
        visibilityPreset.setOnClickListener {
            // Programmatic slider changes refresh both labels without acting as user edits.
            // No view is replaced, so the button retains focus and scroll position.
            profile=highVisibilityControls(profile)
            size.progress=profile.sizeDp
            opacity.progress=profile.opacity
            weatherMotion.isChecked=profile.reduceWeatherMotion
        }
        if(presets!=null) {
            heading(if(suffix=="wide")"Wide display · camera and belt" else "Cover display · camera and belt")
            slider("Camera zoom",78,160,nextZoom,"%"," percent") { nextZoom=it }
            slider("Button size",100,135,nextScale,"%"," percent") { nextScale=it }
            check("Dock the belt below",nextLower) {nextLower=it}
            group.addView(Button(context).apply {
                text="Back to presets"
                isAllCaps=false
                FieldworkSkin.craftButton(this)
                setOnClickListener { scroll.scrollTo(0,0) }
            })
        }
        for(i in 0 until group.childCount) {
            val note=group.getChildAt(i) as? TextView ?: continue
            if(note is Button || note.currentTextColor==FieldworkSkin.amber)continue
            note.setTextColor(if(note.importantForAccessibility==View.IMPORTANT_FOR_ACCESSIBILITY_NO)
                FieldworkSkin.seaGlass else FieldworkSkin.body)
            note.setPadding(dp(4),dp(4),dp(4),dp(4))
        }
    }
    private fun slider(label:String,low:Int,high:Int,value:Int,unit:String,spokenUnit:String,select:(Int)->Unit):SeekBar {
        val caption=TextView(group.context).apply {
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val seek=SeekBar(group.context).apply {
            id=View.generateViewId(); min=low; max=high; progress=value
            minimumHeight=(48*resources.displayMetrics.density).toInt()
            contentDescription=label
            progressTintList=ColorStateList.valueOf(FieldworkSkin.seaGlass)
            thumbTintList=ColorStateList.valueOf(FieldworkSkin.amber)
        }
        fun update(next:Int) {
            caption.text="$label: $next$unit"
            // Android's default state is a normalized slider position, not our actual units.
            ViewCompat.setStateDescription(seek,"$next$spokenUnit")
        }
        update(value); group.addView(caption); group.addView(seek)
        seek.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(bar:SeekBar) {}
            override fun onStopTrackingTouch(bar:SeekBar) {}
            override fun onProgressChanged(bar:SeekBar,progress:Int,fromUser:Boolean) {
                update(progress); if(fromUser) select(progress)
                refreshPreview?.invoke()
            }
        })
        return seek
    }
    private fun check(label:String,initial:Boolean,select:(Boolean)->Unit):CheckBox {
        val row=CheckBox(group.context).apply {
            text=label; isChecked=initial
            setSingleLine(false)
            ellipsize=null
            val states=arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf(android.R.attr.state_checked),intArrayOf())
            buttonTintList=ColorStateList(states,intArrayOf(FieldworkSkin.dim,FieldworkSkin.seaGlass,FieldworkSkin.amber))
            setTextColor(ColorStateList(states,intArrayOf(FieldworkSkin.dim,FieldworkSkin.body,FieldworkSkin.body)))
            setPadding(dp(6),dp(5),dp(4),dp(5))
            minHeight=(48*resources.displayMetrics.density).toInt()
            setOnCheckedChangeListener { _,checked -> select(checked); refreshPreview?.invoke() }
        }
        group.addView(row)
        return row
    }
    fun addNightOptions(current:Float,wide:Boolean) {
        suffix=if(wide)"wide" else "cover"
        nextZoom=(current*100+.5f).toInt().coerceIn(78,160)
        nextScale=night.getInt("scale_$suffix",100).coerceIn(100,135)
        nextLower=night.getBoolean("lower_$suffix",false)
        val book=ControlPresets(group.context,suffix)
        presets=book
        selectedRole=ControlRole.entries.find { it.slot==book.original } ?: ControlRole.EXPLORE
        if(group.childCount>0)populate()
    }
    fun applyNightOptions():Float {
        val edit=night.edit().putInt("scale_$suffix",nextScale).putBoolean("lower_$suffix",nextLower)
            .putFloat("zoom_$suffix",nextZoom/100f)
        presets?.apply(edit) ?: edit.apply()
        return nextZoom/100f
    }
    fun resetNightOptions():Float {
        presets=null
        nextScale=100
        nextLower=false
        nextZoom=if(suffix=="wide")135 else 112
        return applyNightOptions()
    }
    fun result():ControlProfile=profile.normalized()
}
