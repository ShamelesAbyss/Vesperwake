// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Match the live Grove selection to the same immutable strip as canopy().
 * The page's low key is part of the action receipt. Never send the high
 * presentation bits to a verb, or choose a nearby host by distance. */
internal object Sporelight {
    // An explicit Grove choice only. Rust owns the species, ceiling,
    // shelter and remaining time. A painted keeper never grants it.
    const val TEND=136
    fun tended(panel:RootsPanel?,before:Int,after:Int):String? {
        if(panel==null || panel.page!=1 || before<=0 || after!=before-1)return null
        val p=panel.p
        if(p.size!=28 || p[0]!=RootsPanel.QUERY || p[7]<=0 || p[17]!=1 ||
            (3..6).none { p[it]==TEND })return null
        return "Gills fed   /   -1 moss   /   Step clear"
    }

    private const val LIGHT=1 shl 18
    private const val SPENT=1 shl 19
    private const val LEFT=1 shl 20
    private const val BLOCKED=1 shl 21
    private const val WING=1 shl 22

    fun host(page:Int,p:IntArray,trees:IntArray):Int {
        if(page !in 0..1 || p.size!=28 || p[0]!=RootsPanel.QUERY || p[7]<=0 ||
            p[17] !in 2..3 || p[18] !in 1..20 || p[19]<1 || p[19]!=p[20] ||
            p[22] !in 0..65535 || trees.size !in 28..1792 || trees.size%28!=0)return 0
        for(i in trees.indices step 7) {
            if(trees[i]!=p[15] || trees[i+1]!=p[16])continue
            val key=trees[i+6]
            if(key !in 65536..0x7fffff || key and 65535!=p[22] ||
                (key ushr 16 and 3)==0 || key and SPENT!=0 ||
                (key and WING!=0 && !lit(key)) ||
                (key and LIGHT!=0 && key and BLOCKED!=0))return 0
            for(c in 2..4)if(trees[i+c]!=p[15+c])return 0
            return if(trees[i+5]==p[21])key else 0
        }
        return 0
    }

    fun lit(key:Int)=key and LIGHT!=0

    // This receipt tells us which side can take light. Only Rust can
    // certify a shelter after placement. Never promise a crown here.
    fun fieldNote(panel:RootsPanel):String? {
        val key=panel.spore
        if(key==0 || lit(key) || key and BLOCKED!=0)return null
        val left=key and LEFT!=0
        val x=panel.p[15]+if(left)-1 else 1
        val y=panel.p[16]-1
        val bank=if(left)"east" else "west"
        return "“I marked the little shelves. Three days later they were taller than the house.”   — Ivy\n\n"+
            "Try Lumen at $x, $y before cutting. Look $bank of the lamp. In a tall, dry gallery with six steps of unbroken natural floor, the gills may open. Leave the stem standing and check the Field guide."
    }

    fun hint(key:Int,p:IntArray):String {
        val x=p[15]+if(key and LEFT!=0)-1 else 1
        val y=p[16]-1
        val side=if(key and LEFT!=0)"west" else "east"
        return when {
            key and WING!=0 && (3..6).any { p[it]==131 } -> "Lacewing from $side. Prune for 2 moss and 1 Lumen."
            lit(key) && (3..6).any { p[it]==131 } -> "Prune for 2 moss and 1 Lumen. Leave a shoot."
            lit(key) -> "Light caught. Check axe and pack before pruning."
            key and BLOCKED!=0 -> "Clear a place for Lumen beside the root."
            else -> "Set Lumen at $x, $y before the first cut."
        }
    }
}
