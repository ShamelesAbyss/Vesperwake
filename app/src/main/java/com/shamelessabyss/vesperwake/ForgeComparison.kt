// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.view.Gravity
import android.view.View

/** Six measurements from the completed native survey. */
internal class ForgeSurvey private constructor(
    val title:String, val seed:Long, val values:List<Int>
) {
    companion object {
        val labels=listOf("Biomes","Wet columns","Tree sites","Open depths","Sky columns","Relief in tiles")
        fun from(title:String, map:ForgePreview): ForgeSurvey {
            val c=map.columns
            require(c.size==160)
            return ForgeSurvey(title,map.seed,listOf(
                c.map { it.habitat }.distinct().size,
                c.count { it.water<it.surface },
                c.sumOf { it.canopy },
                c.sumOf { Integer.bitCount(it.caves and 0xffff) },
                c.count { it.sky>=0 },
                c.maxOf { it.surface }-c.minOf { it.surface }
            ))
        }
    }
}

internal data class VistaPoint(val layer:VistaLayer,val index:Int)

/** A local pin adds a view and historical readings to an ordinary world code.
 * It never contains a Hero, oath, slot, world name, bitmap or mutable settings. */
internal class ForgePin private constructor(
    val code:String,val point:VistaPoint,val values:List<Int>,val label:String
) {
    fun encode()="$code|${point.layer.name}|${point.index}|${values.joinToString(",")}"
    companion object {
        private val ranges=listOf(1..20,0..160,0..800,0..2560,0..160,0..4095)
        fun capture(code:String,point:VistaPoint,survey:ForgeSurvey):ForgePin? =
            make(code,point,survey.values,survey.seed)

        fun decode(text:String?):ForgePin? {
            if(text==null || text.length !in 1..128)return null
            val parts=text.split('|')
            if(parts.size!=4)return null
            val layer=VistaLayer.values().firstOrNull { it.name==parts[1] } ?: return null
            val point=VistaPoint(layer,parts[2].toIntOrNull() ?: return null)
            val readings=parts[3].split(',').map { it.toIntOrNull() ?: return null }
            return make(parts[0],point,readings,null)
        }
        private fun make(code:String,point:VistaPoint,values:List<Int>,seed:Long?):ForgePin? {
            val entry=ForgeSpec.parse(code) ?: return null
            if((seed!=null && entry.seed!=seed) || point.index !in -1..159)return null
            if(values.size!=ranges.size || values.indices.any { values[it] !in ranges[it] })return null
            val style=ForgeSpec.presets.firstOrNull { it.values.contentEquals(entry.settings) }?.name ?: "Custom"
            val label="$style · ${ForgeChoice.scales[entry.size]} · ${ForgeChoice.levels[entry.difficulty]}"+
                " · ${ForgeChoice.afflictions[entry.affliction]}"+
                "\nSeed ${entry.seed} · ${point.layer.label}"+
                if(point.index<0)" overview" else " ${point.index+1}/160"
            return ForgePin(code,point,values.toList(),label)
        }
    }
}

internal class ForgeComparison(activity:Activity,initial:String?,private val persist:(String?)->Unit,
    private val capture:(ForgeSurvey)->ForgePin?,private val restore:(ForgePin)->Boolean):ForgeControls(activity) {
    val view=column()
    private var current:ForgeSurvey?=null
    private var pin=ForgePin.decode(initial)
    private val reference=column().apply {
        visibility=View.GONE
        setPadding(dp(8),dp(4),dp(8),dp(4))
    }
    private val origin=words("",14,gold,true).apply {
        accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val previous=ForgeSurvey.labels.map { words("",14,gold) }
    private val numbers=ForgeSurvey.labels.map { words("",14,mint) }
    private val keep=action("Pin landscape to compare") {
        current?.let(capture)?.let(::save)
    }
    private val swap=action("Swap") {
        val saved=pin ?: return@action
        val replacement=current?.let(capture) ?: return@action
        if(restore(saved))save(replacement)
    }

    init {
        view.full(keep)
        view.full(reference)
        reference.full(origin)
        reference.full(words("Recall keeps the pin. Swap pins your current landscape. Both clear Permanent Death.",13,dusk),4)
        val recall=action("Recall"){ pin?.let(restore) }
        val clear=action("Clear"){ save(null) }.apply { contentDescription="Clear comparison" }
        // Leave room for the longest label even on a 252 dp comparison panel.
        val stack=recall.paint.measureText(recall.text.toString())+dp(16)>dp(74)
        reference.full(row().apply {
            part(recall)
            part(swap,gap=6)
            if(!stack)part(clear,gap=6)
        },6)
        if(stack)reference.full(clear,6)
        reference.full(row().apply {
            part(words("Sample",13,dusk),1.7f)
            for(label in listOf("Pinned","Now"))
                part(words(label,13,dusk).apply { gravity=Gravity.END })
        },6)
        ForgeSurvey.labels.forEachIndexed { i,label ->
            reference.full(row().apply {
                part(words(label),1.7f)
                part(previous[i].apply { gravity=Gravity.END })
                part(numbers[i].apply { gravity=Gravity.END })
            },3)
        }
        reference.full(words("160 columns, 800 tree sites and 2,560 depths sampled. Relief spans the highest and lowest ground.",13,dusk),6)
        render()
    }

    private fun save(value:ForgePin?) {
        pin=value
        persist(value?.encode())
        render()
    }

    fun update(sample:ForgeSurvey?) {
        current=sample
        render()
    }
    private fun render() {
        val saved=pin
        val live=current
        keep.isEnabled=live!=null
        keep.visibility=if(saved==null)View.VISIBLE else View.GONE
        reference.visibility=if(saved==null)View.GONE else View.VISIBLE
        if(saved==null)return
        swap.isEnabled=live!=null
        val status="Pinned on this device\n"+saved.label
        if(origin.text!=status)origin.text=status
        for(i in numbers.indices) {
            previous[i].text=saved.values[i].toString()
            numbers[i].text=live?.values?.get(i)?.toString() ?: "…"
        }
    }
}
