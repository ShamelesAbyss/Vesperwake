// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Detached projections of RRT1. No active session, player inventory or save is modified. */
internal object HomePlanChecks {
    fun camp()=IntArray(28).apply {
        this[0]=RootsPanel.QUERY; this[1]=372; this[2]=1
        this[3]=215; this[4]=216;this[5]=265
        this[7]=80;this[8]=6;this[10]=1;this[13]=1
        this[15]=67;this[16]=-17;this[18]=72;this[19]=-16
        this[20]=3;this[22]=6;this[23]=3
    }
    fun house()=camp().apply {
        this[3]=219;this[4]=220;this[5]=217;this[6]=224
        this[9]=2;this[17]=1;this[18]=67;this[19]=-17
        this[21]=1;this[22]=0;this[23]=0;this[27]=1
    }
    fun loft()=IntArray(28).apply {
        this[0]=RootsPanel.QUERY;this[1]=502;this[2]=1
        this[3]=132;this[4]=133;this[5]=134;this[6]=135
        this[7]=80;this[8]=6;this[9]=3;this[10]=0b010101
        this[13]=1;this[15]=67;this[16]=-17;this[17]=3;this[18]=3;this[19]=0b101010
    }
    fun verify() {
        fun plan(site:IntArray=camp(),attic:IntArray?=null,dig:IntArray?=null)=
            checkNotNull(HomePlan.read(7,11,site,attic,dig))
        val c=camp()
        val cabin=plan(c)
        val work=cabin.actions.first()
        check(work.verb==215 && work.revision==372 && work.price=="6 timber + 3 earth")
        check(cabin.actions.map{it.verb}==listOf(215,216,265))
        c.fill(0)
        check(cabin.position=="Here  ·  67, -18" && cabin.timber==6)
        val jobs=HomeOrders()
        check(!jobs.queue(cabin,plan().actions.first(),7,11))
        check(!jobs.queue(cabin,work,8,11) && !jobs.queue(cabin,work,7,12))
        check(jobs.queue(cabin,work,7,11) && !jobs.queue(cabin,work,7,11))
        check(jobs.take(7,12)===work && jobs.take(7,12)==null)
        check(jobs.queue(cabin,work,7,11) && jobs.take(7,13)==null)
        check(jobs.queue(cabin,work,7,11) && jobs.take(8,12)==null)
        check(jobs.queue(cabin,work,7,11))
        jobs.cancel()
        check(jobs.take(7,12)==null)
        val low=plan(camp().apply { this[8]=0;this[20]=2 })
        check(low.shortage=="6 timber + 1 earth" && low.actions.isEmpty())
        check(plan(camp().apply { this[13]=0 }).actions.isEmpty())
        check(plan(camp().apply { this[14]=1 }).actions.isEmpty())
        check(plan(camp().apply { this[3]=0 }).actions.none { it.verb==215 })
        check(plan(camp().apply { this[17]=3;this[18]=67;this[19]=-17 }).actions.first().title=="Repair home")
        val ready=house().apply { this[3]=218;this[17]=0;this[18]=72 }
        check(plan(ready).actions.first().verb==218)
        val room=plan(house(),loft())
        fun act(id:Int)=room.actions.single { it.verb==id }
        check(room.atHome && room.loftMask==21)
        check(act(132).afterMask==23 && act(132).revision==502 && "Bran" in act(132).detail)
        check(act(134).afterMask==63 && "Deliveries" in act(134).detail)
        check(act(133).afterMask==5 && act(135).afterMask==0 && "Wick" in act(135).detail)
        check(act(220).success=="Restored 20 life")
        check(room.actions.none { it.verb in listOf(219,217,224,154) })
        val rest=plan(house().apply { this[10]=0;this[4]=221 })
        check(rest.actions.single().success=="Restored 15 life")
        val absent=loft().apply { this[19]=0; this[17]=0;this[3]=0;this[5]=0 }
        check(plan(house(),absent).actions.none { it.verb==132 || it.verb==134 })
        val dig=camp().apply { this[3]=154 }
        check(plan(house(),loft(),dig).actions.none { it.verb==154 })
        val ledge=camp().apply { this[22]=-1;this[23]=-1;this[3]=0 }
        check(plan(ledge,null,dig).actions.any { it.verb==154 })
        ledge[15]=71
        check(plan(ledge,null,dig).actions.none { it.verb==154 })
        for((i,bad) in listOf(0 to 0, 1 to -1, 7 to 0, 8 to 1000, 20 to -1, 22 to 7, 23 to 4)) {
            check(HomePlan.read(7,11,camp().apply { this[i]=bad },null,null)==null)
        }
        for((i,bad) in listOf(0 to 0, 1 to -1, 3 to 135, 7 to 1, 8 to 0, 9 to 4, 10 to -1,
            13 to 3, 15 to 99, 16 to -16, 17 to 6, 18 to 1, 19 to 63)) {
            val invalid=plan(house(),loft().apply { this[i]=bad })
            check(invalid.loftMask==null && invalid.actions.none { it.verb in 132..135 })
        }
    }
}
