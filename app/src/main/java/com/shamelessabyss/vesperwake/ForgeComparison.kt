// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.view.Gravity
import android.view.View

/** Keep the six measurements only. A comparison never holds a decoder,
 * preview bitmap, Hero, save slot or reference to mutable generation settings. */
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

/** Session-local reference for comparing geography while editing. */
internal class ForgeComparison(activity:Activity):ForgeControls(activity) {
    val view=column()
    private var current:ForgeSurvey?=null
    private var pin:ForgeSurvey?=null
    private val reference=column().apply {
        visibility=View.GONE
        setPadding(dp(8),dp(4),dp(8),dp(4))
    }
    private val origin=words("",14,gold,true)
    private val previous=ForgeSurvey.labels.map { words("",14,gold) }
    private val numbers=ForgeSurvey.labels.map { words("",14,mint) }
    private val toggle=action("Pin landscape to compare") {
        if(pin==null) {
            val sample=current ?: return@action
            pin=sample
            origin.text="Pinned  ·  ${sample.title}\nSeed ${sample.seed}"
        } else pin=null
        render()
    }

    init {
        view.full(toggle)
        view.full(reference)
        reference.full(origin)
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

    fun update(sample:ForgeSurvey?) {
        current=sample
        render()
    }
    private fun render() {
        val saved=pin
        val live=current
        toggle.isEnabled=saved!=null || live!=null
        toggle.text=if(saved==null)"Pin landscape to compare" else "Clear comparison"
        reference.visibility=if(saved==null)View.GONE else View.VISIBLE
        if(saved==null)return
        for(i in numbers.indices) {
            previous[i].text=saved.values[i].toString()
            numbers[i].text=live?.values?.get(i)?.toString() ?: "…"
        }
    }
}
