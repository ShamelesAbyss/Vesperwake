// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object ShearlightChecks {
    fun verify() {
        val b=LumenQuadBatch(17)
        val crowded=LumenQuadBatch(16,10)
        val epoch=26L
        for(zone in 1..3)for(relay in 0..1)for(west in 0..1) {
            val key=16088 or (zone shl 16) or (1 shl 18) or (west shl 20) or (relay shl 22)
            val row=IntArray(28)
            intArrayOf(-22,44,2,15,3,-1,key).copyInto(row)
            val p=IntArray(28)
            p[0]=RootsPanel.QUERY
            p[3]=131
            p[7]=100
            p[9]=1
            intArrayOf(-22,44,2,15,3,3,-1,16088).copyInto(p,15)
            p[24]=1
            val panel=RootsPanel(1,p,row,IntArray(0))
            val after=p.copyOf().also { it[24]=0; it[15]=-19 }
            fun paid(a:IntArray=after,moss:Int=3,lumen:Int=1)=
                Shearlight.paid(panel,a,1,0,moss,lumen,4,7,9,epoch,60,-21.5,43.28)
            val cut=checkNotNull(paid())
            check(cut.relay==(relay==1) && cut.zone==zone && cut.left==(west==1))
            check(!cut.spent(row))
            val spent=row.copyOf().also {
                it[2]=1; it[4]=0; it[6]=16088 or (zone shl 16) or (1 shl 19)
            }
            check(cut.spent(spent))
            for(i in 0..6)check(!cut.spent(spent.copyOf().also { it[i]++ }))
            check(paid(p)==null && paid(lumen=0)==null && paid(moss=1)==null && paid(moss=4)==null)
            for(i in intArrayOf(0,8,9,24,25))check(paid(after.copyOf().also { it[i]++ })==null)
            check(!cut.live(4,7,9,epoch,59,-21.5,43.28) &&
                !cut.live(4,7,9,epoch,92,-21.5,43.28) &&
                !cut.live(5,7,9,epoch,60,-21.5,43.28) &&
                !cut.live(4,8,9,epoch,60,-21.5,43.28) &&
                !cut.live(4,7,8,epoch,60,-21.5,43.28) &&
                !cut.live(4,7,9,epoch+1,60,-21.5,43.28) &&
                !cut.live(4,7,9,epoch,60,-21.4,43.28))
            var mask=0
            for(tick in 60L..91L) {
                check(cut.live(4,7,9,epoch,tick,-21.5,43.28))
                val pose=cut.pose(tick)
                mask=mask or (1 shl pose.shearStep)
                b.clear()
                ShearlightArt.draw(b,cut,pose,tick,96f,96f,32f,-21.5,43.28)
                check(b.count==7+relay*10 && b.dropped==0)
                for(q in 0 until b.count) {
                    val i=q*16
                    check(b.floats[i]<b.floats[i+2] && b.floats[i+1]<b.floats[i+3])
                }
                ShearlightArt.draw(crowded,cut,pose,tick,96f,96f,32f,-21.5,43.28)
                check(crowded.attempted==0)
            }
            check(mask==255)
            row[6]=key xor (1 shl 18)
            check(paid()==null)
        }
    }
}
