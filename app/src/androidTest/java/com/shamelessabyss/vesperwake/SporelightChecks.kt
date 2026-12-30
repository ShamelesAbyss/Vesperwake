// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object SporelightChecks {
    fun verify() {
        // A field selection and its matching column from the west bank.
        val p=IntArray(28).apply {
            this[0]=RootsPanel.QUERY
            this[3]=124
            this[7]=100
            this[9]=1
            this[15]=-19
            this[16]=44
            this[17]=2
            this[18]=15
            this[19]=3
            this[20]=3
            this[21]=1
            this[22]=56620
        }
        val grove=IntArray(28)
        p.copyInto(grove,7,15,20)
        grove[12]=p[21]
        fun show(key:Int,page:Int=1):RootsPanel {
            grove[13]=key
            return RootsPanel(page,p.copyOf(),grove.copyOf(),IntArray(0))
        }
        for(zone in 1..3) {
            val host=p[22] or (zone shl 16)
            val lit=host or (1 shl 18)
            val east=checkNotNull(Sporelight.fieldNote(show(host,0)))
            val west=checkNotNull(Sporelight.fieldNote(show(host or (1 shl 20))))
            check("-18, 43" in east && "west of the lamp" in east)
            check("-20, 43" in west && "east of the lamp" in west)
            for(key in listOf(lit,lit or (1 shl 22),host or (1 shl 21),host or (1 shl 19),host xor 1))
                check(Sporelight.fieldNote(show(key))==null)
            check(Sporelight.fieldNote(show(host,2))==null)
            check(show(host).status.contains("-18, 43"))
            check(show(host or (1 shl 20)).status.contains("-20, 43"))
            check(show(host or (1 shl 21)).status.startsWith("Clear"))
            check(show(lit).label(6)=="Chop" && !show(lit).status.contains("1 Lumen"))
            p[4]=131
            for(id in listOf(lit,lit or (1 shl 20))) {
                val panel=show(id)
                check(panel.label(7)=="Prune +Lumen" && panel.status.contains("2 moss and 1 Lumen"))
                check(show(id,0).spore==id && show(id,3).spore==0)
                val b=LumenQuadBatch(8,2).apply { artReady=true }
                panel.canopy(b,384f,384f,-18.5,44.0,28f,0L)
                check(b.count==1 && b.floats[8].toInt()==id)
            }
            val wing=1 shl 22
            for(west in listOf(false,true)) {
                val key=(lit or wing) or (if(west)1 shl 20 else 0)
                val panel=show(key)
                check(panel.spore==key && panel.status.startsWith("Lacewing from "+if(west)"west" else "east"))
                check(panel.label(7)=="Prune +Lumen")
                val b=LumenQuadBatch(8,2).apply { artReady=true }
                panel.canopy(b,384f,384f,-18.5,44.0,28f,93L)
                check(b.count==1 && b.floats[8].toInt()==key)
                for(bad in listOf(host or wing,key or (1 shl 19),key or (1 shl 21),key or (1 shl 23)))
                    check(show(bad).spore==0)
            }
            for(key in listOf(0,p[22],lit xor 1,lit or (1 shl 19),lit or (1 shl 21),Int.MAX_VALUE)) {
                val panel=show(key)
                check(panel.spore==0 && panel.label(7)=="Prune +2 moss")
            }
            for(i in 7..12) {
                grove[i]++
                check(show(lit).spore==0)
                grove[i]--
            }
            p[4]=0
        }
        println("SPORELIGHT_HINT_PASS zones=3 sides=2 stale=6")
    }
}
