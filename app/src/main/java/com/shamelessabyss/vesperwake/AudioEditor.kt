package com.shamelessabyss.vesperwake

import android.content.Context
import android.view.View
import android.widget.*
import com.shamelessabyss.vesperwake.core.*

/** Settings are separate from world/save bytes. Changes commit only on Apply. */
internal class AudioEditor(context:Context,start:AudioSettings,resumeOutput:()->Unit) {
    private var settings=start.sanitized()
    private val group=LinearLayout(context).apply {
        orientation=LinearLayout.VERTICAL
        val pad=(18*resources.displayMetrics.density).toInt(); setPadding(pad,pad,pad,pad)
    }
    val scroll=ScrollView(context).apply { addView(group) }
    init {
        group.addView(CheckBox(context).apply {
            text="Game sound enabled"; isChecked=settings.enabled
            minHeight=(48*resources.displayMetrics.density).toInt()
            setOnCheckedChangeListener { _,checked -> settings=settings.copy(enabled=checked) }
        })
        for(channel in AudioChannel.entries) {
            val value=when(channel) { AudioChannel.MASTER->settings.master; AudioChannel.MUSIC->settings.music
                AudioChannel.AMBIENCE->settings.ambience; AudioChannel.SFX->settings.sfx
                AudioChannel.CINEMATIC->settings.cinematic; AudioChannel.CREATURES->settings.creatures }
            val caption=TextView(context)
            val label=if(channel==AudioChannel.SFX) "SFX" else channel.name.lowercase().replaceFirstChar { it.uppercase() }
            val slider=SeekBar(context).apply {
                id=View.generateViewId(); max=100; progress=value; contentDescription="Audio $label"
                minimumHeight=(48*resources.displayMetrics.density).toInt()
            }
            caption.labelFor=slider.id
            caption.text="$label: $value%"
            slider.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(bar:SeekBar) {}
                override fun onStopTrackingTouch(bar:SeekBar) {}
                override fun onProgressChanged(bar:SeekBar,progress:Int,fromUser:Boolean) {
                    caption.text="$label: $progress%"
                    if(fromUser) settings=settings.withVolume(channel,progress)
                }
            })
            group.addView(caption); group.addView(slider)
        }
        group.addView(Button(context).apply {
            text="Resume audio output"; isAllCaps=false
            contentDescription="Resume audio output after an interruption or unplugged headphones"
            setOnClickListener { resumeOutput() }
        })
        group.addView(TextView(context).apply { text="Offline playback. Headphone removal stops output until you resume it." })
    }
    fun result():AudioSettings=settings.sanitized()
}
