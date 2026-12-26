// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Real menu-to-plan translation, independent of drawing and file storage. */
internal object ForgeChoiceChecks {
    @JvmStatic fun main(args:Array<String>)=verify()
    fun verify() {
        val first=HeroIdentity.newHero().copy(name="Wren")
        val second=HeroIdentity.newHero().copy(name="Wren")
        val draft=ForgeChoice(Long.MIN_VALUE,first)
        check(draft.title=="Continental · Nightfall")
        check(draft.plan("","")?.seed==Long.MIN_VALUE.toString())
        check(draft.plan("bad|name","1")==null)
        for(bad in listOf("1e4","-","0 ","9223372036854775808","-9223372036854775809")){
            check(draft.plan("",bad)==null && draft.share(bad)==null)
        }
        check(ForgeSpec.names.size==ForgeSpec.COUNT && ForgeSpec.sections.size==ForgeSpec.COUNT)
        check(ForgeChoice.scales.size==ForgeSpec.sizes.size && ForgeChoice.scales.size==7)
        var plans=0
        for((i,profile) in ForgeSpec.presets.withIndex()) for(size in 0..6)
            for(mode in 0..2)for(seed in listOf("",Long.MAX_VALUE.toString(),"142","+2","0")){
            profile.values.copyInto(draft.values)
            draft.size=size
            draft.difficulty=mode
            draft.oath=true
            val code=checkNotNull(draft.share(seed))
            check(!code.contains(first.name) && !code.contains(first.id.toString()))
            val plan=checkNotNull(draft.plan("Starfall",seed))
            check(plan.selection?.hero==first && plan.oath==first && plan.name=="Starfall")
            check(plan.unified && plan.overdrive && plan.continentalSize==size)
            check(plan.forge.contentEquals(profile.values))
            draft.values.fill(-3)
            val actual=checkNotNull(draft.recall(code))
            check(plan.seed==actual && !draft.oath && draft.hero==first && draft.style==i)
            check(draft.difficulty==mode && draft.size==size)
            check(plan.forge!==draft.values && plan.forge.contentEquals(draft.values))
            check(draft.share(actual)==code)
            plans++
        }
        for(axis in 0 until ForgeSpec.COUNT)for(level in -3..3) {
            draft.values.fill(0)
            draft.values[axis]=level
            val encoded=checkNotNull(draft.share("142"))
            val clone=ForgeChoice(1L,null)
            check(clone.recall(encoded)=="142")
            val plan=checkNotNull(clone.plan("Custom","142"))
            check(plan.forge.contentEquals(draft.values) && plan.forge[axis]==level)
        }
        draft.oath=true
        draft.hero=second
        check(!draft.oath)
        draft.oath=true
        val saved=checkNotNull(draft.share("4"))
        check(draft.recall(saved.dropLast(1))==null && draft.oath && draft.share("4")==saved)
        draft.classic=true
        draft.oath=true
        val classic=checkNotNull(draft.plan("Old","4"))
        check(!draft.oath && classic.oath==null && !classic.unified && classic.continentalSize==null)
        check(classic.forge.all { it==0 } && draft.share("4")==null)
        draft.hero=null
        draft.classic=false
        draft.oath=true
        check(!draft.oath && draft.plan("","5")?.selection?.hero==null)
        val codes=(1..9).map { checkNotNull(draft.share(it.toString())) }
        val broken="not-a-code\n"+codes.first()+"\n"+codes.joinToString("\n")
        check(ForgeChoice.saved(broken)==codes.take(ForgeChoice.FAVORITES))
        println("FORGE_CHOICE_PASS "+plans+" plans, 168 independent axis settings, signed seeds, separate Hero/oath, snapshots, legacy and favorites")
    }
}
