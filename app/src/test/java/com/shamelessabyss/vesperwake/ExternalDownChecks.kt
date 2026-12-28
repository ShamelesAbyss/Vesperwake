// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.ControlProfile

/** Run on the host JVM alongside the other standalone control checks. */
internal object ExternalDownChecks {
    @JvmStatic fun main(args:Array<String>) {
        val grip=ExternalDown()
        for(threshold in listOf(40,65,90)) {
            val profile=ControlProfile(downThreshold=threshold,stickJump=false)
            val limit=threshold/100.0
            fun sample(down:Double,move:Double=0.0,jumped:Boolean=false):Boolean =
                grip.sample(ExternalAxes(move=move,aimY=1.0,down=down),profile,jumped)
            grip.reset()
            check(!sample(0.0) && !sample(-1.0) && !sample(Double.NaN))
            check(!sample(limit-.01) && !sample(limit,1.0) && !sample(limit,-1.0))
            check(sample(limit))
            check(sample(limit-.08) && !sample(limit-.15))
            check(sample(1.0,1.0) && sample(1.0,-1.0))
            check(!sample(1.0,jumped=true))
            repeat(30) { check(!sample(1.0)) }
            check(!sample(0.0) && sample(1.0))
            check(!grip.sample(ExternalAxes(down=1.0),profile.copy(stickDown=false),false))
            check(!sample(1.0,jumped=true) && !sample(1.0))
            grip.reset()
            check(sample(1.0))
        }
        val lease=ExternalAnalogLease()
        val held=ExternalAxes(down=.8)
        lease.revoke(7,held)
        check(!lease.accept(7,held) && lease.accept(8,held))
        check(!lease.accept(7,ExternalAxes()) && lease.accept(7,held))
        println("EXTERNAL_DOWN_PASS thresholds, diagonals, release, jump priority, reset and neutral rearm")
    }
}
