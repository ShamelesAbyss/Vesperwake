// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.Sandbox

/** Read-only checks against the same snapshot formats as the pack. */
internal object CraftingCodexChecks {
    fun patterns()=checkNotNull(NightEquipment.from(patternWords()))
    fun patternWords():IntArray {
        val p=IntArray(28) { 1 }
        p[0]=RootsPanel.QUERY
        // A packed buckler. Equipping the Windlass would stow it.
        p[8]=9 or (1 shl 8) or (1 shl 16) or (6 shl 17)
        p[5]=0
        p[6]=0
        p[14]=1 or (0x8a shl 24)
        p[19]=11 or (0x8f shl 24)
        p[22]=11 or (0x8f shl 24)
        for(i in 20..25)p[i+2]=p[i+2] and 255.inv() or 11
        return p
    }
    fun stores(action:Int=204):NightStores {
        val page=IntArray(28).apply {
            this[0]=RootsPanel.QUERY;this[7]=100;this[8]=1
            this[9]=0x02000201;this[27]=KIT_LAST
        }
        val river=page.copyOf().apply { this[5]=action;this[22]=3 }
        val stores=NightStores.from(page,null,page,intArrayOf(0,3,1,0),river)
        page.fill(0)
        river.fill(0)
        return stores
    }
    fun verify() {
        val stock=BackpackCatalog.fromStock(4,0,1,0,false)
        val kit=patterns()
        val stores=stores()
        val kiln=checkNotNull(WayfireKiln.read(KilnChecks.frame()))
        val index=CodexIndex(stock,kit,stores,true,kiln,true)
        check(index.entries.size==37 && index.entries.distinctBy { it.key }.size==37)
        check(index.filter("windlass iron","Field bench",false).single().key=="kit.26")
        check(index["kit.6"]?.summary=="Worn" && index["kit.6"]?.ready==false)
        check(checkNotNull(index["kit.1"]).notes.any { "3 to 5 tiles" in it })
        check(checkNotNull(index["kit.13"]).notes.any { "riposte" in it && "Guard" in it })
        val bow=checkNotNull(index["kit.26"])
        check(bow.notes.any { "single arrow" in it })
        check(bow.shortage=="1 Wood, 2 Iron" && "kit.12" in bow.paths && "river.2" in bow.paths)
        check(bow.notes.any { "Stows Buckler" in it } && bow.notes.any { "needs arrows" in it })
        check(index["kit.22"]?.shortage=="1 Silver, 2 Slag, 3 Crystal")
        check(index["kit.23"]?.shortage=="1 Silver, 2 Slag, 4 Amber")
        check(index["plan.mossbound-pick"]?.shortage=="1 Moss, 1 Stone")
        check(index["river.2"]?.shortage=="2 Copper ore, 1 Stone")
        check(index["kiln.1"]?.costs?.first()?.held==5L)
        check(index["kiln.2"]?.costs?.last()==CodexCost("Copper coins",45L,8))
        check(index["kiln.3"]?.status=="Light 2 wayfires to unlock")
        check(index.filter("","Wayfire kiln",true).map { it.key }==listOf("kiln.0","kiln.2"))
        check(index.filter("",null,true).map { it.key }.toSet()==
            setOf("plan.press-stone","kit.3","kit.4","kiln.0","kiln.2","river.1"))
        // A grate supersedes the tool in River. Supply counts alone must
        // never expose an inactive action as craftable.
        val blocked=CodexIndex(stock,kit,stores(195),true,null,true)
        check(blocked["river.1"]?.ready==false && blocked["kit.1"]?.ready==false)
        check(blocked["kit.6"]?.complete==true)
        val absent=CodexIndex(stock,kit,null,true,null,true)
        check(absent["kit.22"]?.costs?.all { it.missing==null }==true)
        check(absent["river.1"]==null && absent["kiln.2"]==null)
        val classic=CodexIndex(stock,null,null,false,null,true)
        check(classic.entries.size==3 && classic["kit.1"]==null)
        val down=CodexIndex(stock,kit,stores,false,kiln,false)
        check(down.entries.none { it.ready } && down["kit.26"]==null && down["kiln.0"]==null)
        val full=CodexIndex(BackpackCatalog.fromStock(8,3,Sandbox.MAX_EDITS,2,true),null,null,false,null,true)
        check(full["plan.mossbound-pick"]?.ready==false && full["plan.press-stone"]?.ready==false)
        val camp=IntArray(28).apply {this[0]=RootsPanel.QUERY;this[7]=100;this[22]=3;this[23]=2}
        check(NightStores.from(null,camp,null,null).cabin.any { "3 timber + 2 earth" in it })
    }
}
