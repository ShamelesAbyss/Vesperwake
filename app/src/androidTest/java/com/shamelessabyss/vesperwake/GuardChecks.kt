// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object GuardChecks {
    fun verify() {
        fun page(guard:Int=0)=RootsPanel(0,IntArray(28).apply { this[7]=98 },
            IntArray(0),IntArray(0),worn=33,guarding=guard)
        val quiet=page()
        check(GuardMotion.age(12,2,100,98)==0)
        check(GuardMotion.age(0,4,98,98)==4)
        check(GuardMotion.age(5,0,98,98)==5)
        check(GuardMotion.age(5,1,98,100)==12)
        check(GuardMotion.age(5,1,98,0)==12)
        for(dt in listOf(-1L,9L,40L))check(GuardMotion.age(12,dt,100,98)==12)
        val hit=(0..11).map { GuardMotion.layer(TrailPose.REST,quiet,0,it,true) }
        check(hit.map { it.slot }==(100..105).flatMap { listOf(it,it) })
        for(body in TrailPose.entries) {
            if(body.slot !in 12..17)check(GuardMotion.layer(body,quiet,0,1,true)==body)
            check(GuardMotion.layer(body,quiet,0,1,false)==body)
        }
        val guard=page(23)
        val poses=(24 downTo 1).map { GuardMotion.layer(TrailPose.BRACE,page(it),0,0,true) }
        check(poses.distinct().map { it.slot }==listOf(94,95,96))
        val trail=(90 downTo 82).map { GuardMotion.layer(TrailPose.DEFLECT,guard,it,0,true) }
        check(trail.map { it.slot }==(97..99).flatMap { listOf(it,it,it) })
        for(left in listOf(true,false)) {
            val full=LumenQuadBatch(120,24)
            val tight=LumenQuadBatch(35,24)
            for((age,body) in trail.withIndex()) {
                full.clear()
                GuardMotion.glint(tight,body,90-age,16f,24f,32f,left)
                check(tight.count==0 && tight.dropped==0)
                GuardMotion.glint(full,body,90-age,16f,24f,32f,left)
                check(full.count==12 && full.dropped==0)
                for(i in 0 until full.count)check((full.floats[i*16]<16f)==left)
            }
            for(body in (trail+poses+hit).distinct()) {
                full.clear()
                full.surveyor(22,16f,24f,32f,left,body)
                val armed=if(body.hurt)quiet else guard
                check(armed.outfit(full,16f,24f,32f,left,22,false,pose=body))
                check(full.dropped==0 && full.criticalDrops==0)
                // Only the raised shield must cover the shaft.
                val q=(full.count-(if(body.buckler)1 else 2))*16
                val mid=(full.floats[q]+full.floats[q+2])*.5f
                val hand=16f+(if(left)-1 else 1)*(11.5f+body.handX)
                if(body.buckler)check(kotlin.math.abs(mid-hand) in 2f..4f)
                else check((mid>16)==left)
            }
        }
    }
}
