// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Only the cloth, pack and body move. Rust pauses the world at zero
 * health. Do not borrow a simulation tick or persist a playback timer. */
internal class Lastwick private constructor(private val start:Long,private val rising:Boolean) {
    companion object {
        fun next(prior:Lastwick?,sameField:Boolean,wasDown:Boolean?,down:Boolean,
            acceptedRespawn:Boolean,quiet:Boolean,now:Long):Lastwick? {
            if(!sameField || wasDown==null)return null
            if(down)return if(!wasDown)Lastwick(now,false) else prior?.takeUnless { it.rising }
            if(!quiet)return null
            if(wasDown)return if(acceptedRespawn)Lastwick(now,true) else null
            return prior?.takeIf { it.rising && it.step(now)>=0 }
        }

        fun frame(motion:Lastwick?,down:Boolean,animate:Boolean,quiet:Boolean,now:Long):Int {
            if(down)return if(animate && motion!=null && !motion.rising)motion.step(now) else 5
            if(!animate || !quiet || motion==null || !motion.rising)return -1
            return motion.step(now)
        }
    }

    private fun step(now:Long):Int {
        val age=now-start
        // A long recoil, a quick buckle, one small rebound of the wick.
        return if(!rising)when {
            age<72_000_000L -> 0
            age<131_000_000L -> 1
            age<178_000_000L -> 2
            age<217_000_000L -> 3
            age<305_000_000L -> 4
            else -> 5
        } else when {
            age<64_000_000L -> 6
            age<124_000_000L -> 7
            age<177_000_000L -> 8
            age<222_000_000L -> 9
            age<270_000_000L -> 10
            age<335_000_000L -> 11
            else -> -1
        }
    }
}
