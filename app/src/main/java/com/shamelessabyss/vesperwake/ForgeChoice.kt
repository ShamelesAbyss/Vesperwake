// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.WorldSlots

/** Editable menu choices only. The actual descriptor, geometry and
 * validation belong to ForgeSpec and the native creation pipeline. */
internal class ForgeChoice(val rolled:Long,initial:HeroIdentity?) {
    var hero=initial
        set(value) { if(value!=field)oath=false; field=value }
    var classic=false
        set(value) { if(value)oath=false; field=value }
    var oath=false
        set(value) { field=value && hero!=null && !classic }
    var size=2
    var difficulty=1
    var affliction=0
        set(value) { require(value in 0..3); field=value }
    val values=IntArray(ForgeSpec.COUNT)
    val style get()=ForgeSpec.presets.indexOfFirst { it.values.contentEquals(values) }
    val title get()=if(classic)"Classic · original terrain" else
        (ForgeSpec.presets.getOrNull(style)?.name ?: "Custom")+" · Nightfall"
    fun seed(input:String)=if(input.isEmpty())rolled else WorldSlots.parseSeed(input)
    fun share(input:String):String? {
        if(classic)return null
        val value=seed(input) ?: return null
        return ForgeSpec.share(value,size,difficulty,values,affliction)
    }
    fun recall(text:String):String? {
        val code=ForgeSpec.parse(text) ?: return null
        code.settings.copyInto(values)
        size=code.size
        difficulty=code.difficulty
        affliction=code.affliction
        classic=false
        oath=false
        return code.seed.toString()
    }
    fun plan(caption:String,input:String):ExpeditionPlan? {
        val name=caption.trim()
        if(name.isNotEmpty() && !HeroIdentity.validName(name))return null
        val value=seed(input) ?: return null
        val modern=!classic
        return ExpeditionPlan(value.toString(),size.takeIf { modern },difficulty,
            oath=hero?.takeIf { modern && oath },watershed=false,overdrive=modern,
            unified=modern,name=name,selection=ExpeditionHero(hero),
            forge=if(modern)values.copyOf() else IntArray(ForgeSpec.COUNT),
            affliction=if(modern)affliction else 0)
    }

    companion object {
        const val FAVORITES=6
        val afflictions=listOf("Fatebound","Nullbloom","Gilded Rot","Convergence")
        fun savedAffliction(id:Int?):String?=when(id) {
            0 -> "Unawakened"
            1,2,3 -> afflictions[id]
            else -> null
        }
        val scales=listOf("Tiny","Small","Medium","Large","Vast","Colossal","Titanic")
        val travel=listOf("The shortest crossings and lightest generation.",
            "Short routes for a quicker first outing.","Room for a long trek between shores.",
            "Longer crossings and more room to settle.","Far horizons and long return journeys.",
            "Very long expeditions. Allow extra generation time.",
            "The longest crossings and heaviest generation.")
        val levels=listOf("Easy","Medium","Hard")
        val rules=listOf("Longer attack warnings.","Standard warnings and hunt life.","One less life in hunts.")
        fun saved(raw:String)=raw.lineSequence().filter { ForgeSpec.parse(it)!=null }
            .distinct().take(FAVORITES).toList()
    }
}
