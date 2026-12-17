package com.shamelessabyss.vesperwake

import android.content.Context
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.shamelessabyss.vesperwake.core.ControlProfile
import com.shamelessabyss.vesperwake.core.highVisibilityControls

/** UI preferences, never mixed with or allowed to overwrite a world save. */
internal class ControlStore(context:Context) {
    private val data=context.getSharedPreferences("vesper_controls_v1",Context.MODE_PRIVATE)
    fun read():ControlProfile = try {
        ControlProfile(
            sizeDp=data.getInt("size",53),opacity=data.getInt("opacity",75),
            deadZonePercent=data.getInt("dead_zone",18),sensitivity=data.getInt("sensitivity",100),
            activationStart=data.getInt("activation_start",61),activationWidth=data.getInt("activation_width",42),
            fixed=data.getBoolean("fixed",false),mirrored=data.getBoolean("mirrored",false),
            pinch=data.getBoolean("pinch",ControlProfile().pinch),autoMine=data.getBoolean("auto_mine",ControlProfile().autoMine),
            haptics=data.getBoolean("haptics",true),autoHop=data.getBoolean("auto_hop",false),
            immersive=data.getBoolean("immersive",false),compactLandscape=data.getBoolean("landscape",false),cameraPeek=data.getBoolean("camera_peek",false),
            stickJump=data.getBoolean("stick_jump",ControlProfile().stickJump),
            holdBuildAim=data.getBoolean("hold_build_aim",false),
            reduceWeatherMotion=data.getBoolean("reduce_weather_motion",false)
        ).normalized()
    } catch(_:ClassCastException) { ControlProfile() }
    fun write(value:ControlProfile) {
        val v=value.normalized()
        data.edit().putInt("size",v.sizeDp).putInt("opacity",v.opacity)
            .putInt("dead_zone",v.deadZonePercent).putInt("sensitivity",v.sensitivity)
            .putInt("activation_start",v.activationStart).putInt("activation_width",v.activationWidth)
            .putBoolean("fixed",v.fixed).putBoolean("mirrored",v.mirrored)
            .putBoolean("pinch",v.pinch).putBoolean("auto_mine",v.autoMine)
            .putBoolean("haptics",v.haptics).putBoolean("auto_hop",v.autoHop)
            .putBoolean("immersive",v.immersive).putBoolean("landscape",v.compactLandscape).putBoolean("camera_peek",v.cameraPeek)
            .putBoolean("stick_jump",v.stickJump)
            .putBoolean("hold_build_aim",v.holdBuildAim)
            .putBoolean("reduce_weather_motion",v.reduceWeatherMotion).apply()
    }
}

internal class ControlsEditor(context:Context,start:ControlProfile) {
    private var profile=start.normalized()
    private val group=LinearLayout(context).apply {
        orientation=LinearLayout.VERTICAL
        val pad=(18*resources.displayMetrics.density).toInt()
        setPadding(pad,pad/2,pad,pad/2)
    }
    val scroll=ScrollView(context).apply { addView(group) }
    init {
        val visibilityPreset=Button(group.context).apply {
            text="Load visibility preset"
            isAllCaps=false
            minHeight=(48*resources.displayMetrics.density).toInt()
        }
        group.addView(visibilityPreset)
        group.addView(TextView(group.context).apply {
            text="Larger, more opaque sticks where they fit, and less moving weather. Tap Apply to keep these settings."
        })
        group.addView(TextView(group.context).apply {
            text="Floating grips start at your touch anywhere in the matching screen half. Buttons keep touch priority."
        })
        val size=slider("Stick size",34,76,profile.sizeDp," dp"," density-independent pixels") { profile=profile.copy(sizeDp=it) }
        val opacity=slider("Stick opacity",35,100,profile.opacity,"%"," percent") { profile=profile.copy(opacity=it) }
        slider("Dead zone",5,50,profile.deadZonePercent,"%"," percent") { profile=profile.copy(deadZonePercent=it) }
        slider("Movement sensitivity",50,175,profile.sensitivity,"%"," percent") { profile=profile.copy(sensitivity=it) }
        slider("Fixed-stick top area",42,82,profile.activationStart,"% down"," percent from the top, in fixed mode") { profile=profile.copy(activationStart=it) }
        slider("Fixed-stick side area",18,48,profile.activationWidth,"% per side"," percent per side, in fixed mode") { profile=profile.copy(activationWidth=it) }
        check("Fixed grips",profile.fixed) { profile=profile.copy(fixed=it) }
        check("Left-handed layout",profile.mirrored) { profile=profile.copy(mirrored=it) }
        check("Pinch to zoom",profile.pinch) { profile=profile.copy(pinch=it) }
        check("Upper screen camera peek",profile.cameraPeek) { profile=profile.copy(cameraPeek=it) }
        check("Auto-mine with aim stick (off: aim only; hold Use to mine)",profile.autoMine) { profile=profile.copy(autoMine=it) }
        check("Upward move-stick jump (off: manual Jump button)",profile.stickJump) { profile=profile.copy(stickJump=it) }
        check("Hold Tool to keep Earth or Stone aim for one Use",profile.holdBuildAim) { profile=profile.copy(holdBuildAim=it) }
        check("Single-step jump assist",profile.autoHop) { profile=profile.copy(autoHop=it) }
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
    }
    private fun slider(label:String,low:Int,high:Int,value:Int,unit:String,spokenUnit:String,select:(Int)->Unit):SeekBar {
        val caption=TextView(group.context).apply {
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val seek=SeekBar(group.context).apply {
            id=View.generateViewId(); min=low; max=high; progress=value
            contentDescription=label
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
            }
        })
        return seek
    }
    private fun check(label:String,initial:Boolean,select:(Boolean)->Unit):CheckBox {
        val row=CheckBox(group.context).apply {
            text=label; isChecked=initial
            minHeight=(48*resources.displayMetrics.density).toInt()
            setOnCheckedChangeListener { _,checked -> select(checked) }
        }
        group.addView(row)
        return row
    }
    fun result():ControlProfile=profile.normalized()
}
