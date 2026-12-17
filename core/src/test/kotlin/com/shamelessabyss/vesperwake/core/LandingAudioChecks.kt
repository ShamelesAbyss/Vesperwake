package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer

object LandingAudioChecks {
    fun run() {
        check(LandingAudio.gains(0.0)==StereoGains(.25f,.25f))
        check(LandingAudio.gains(-0.0)==LandingAudio.gains(0.0))
        check(LandingAudio.gains(LandingAudio.FULL_GAIN_SPEED)==StereoGains.UNITY)
        check(LandingAudio.gains(Double.MAX_VALUE)==StereoGains.UNITY)
        for(invalid in listOf(Double.NaN,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY,-1.0,-Double.MIN_VALUE))
            check(LandingAudio.gains(invalid)==StereoGains.SILENT)
        var previous=0f
        for(i in 0..4000) {
            val velocity=LandingAudio.FULL_GAIN_SPEED*i/2000.0
            val weights=LandingAudio.gains(velocity)
            check(weights.left.isFinite() && weights.left in LandingAudio.QUIET_GAIN..1f)
            check(weights.left==weights.right && weights.left>=previous)
            check(LandingAudio.gains(velocity)==weights)
            previous=weights.left
        }
        val soft=LandingAudio.gains(.1)
        val hard=LandingAudio.gains(.4)
        check(soft.left<hard.left)
        val settings=AudioSettings(true,80,70,60,85)
        val policy=AudioPolicy().apply { resume() }
        for(focus in listOf(AudioFocusState.GAIN,AudioFocusState.DUCK,AudioFocusState.GAIN)) {
            policy.focusChanged(focus)
            for(percent in listOf(0,25,50,100)) {
                val gain=settings.withVolume(AudioChannel.SFX,percent).effective(AudioChannel.SFX)*.55f*policy.routeGain
                for(weights in listOf(soft,hard)) {
                    check(weights.leftAt(gain)==weights.left*gain)
                    check(weights.rightAt(gain)==weights.right*gain)
                    check(weights.leftAt(gain) in 0f..gain)
                    check(weights.leftAt(gain)==weights.rightAt(gain))
                }
                if(gain>0f) check(soft.leftAt(gain)<hard.leftAt(gain))
            }
        }
        seededPhysics()
        println("LANDING_AUDIO_PASS bounded monotone centered dynamics, invalid silence, retained volume/focus weights, actual velocity and exact seeded save parity")
    }

    private fun seededPhysics() {
        val world=Sandbox.begin(6)
        val control=Sandbox.begin(6)
        var rising=false; var falling=false; var jumpLandings=0
        repeat(128) { tick ->
            val saved=world.encode()
            val incoming=world.verticalVelocity
            // This is the actual private physics value already encoded in the save,
            // not a difference estimate or a duplicate gravity calculation.
            check(incoming==ByteBuffer.wrap(saved).getDouble(32))
            check(incoming in -.30.. .42)
            repeat(4) { LandingAudio.gains(world.verticalVelocity) }
            check(world.encode().contentEquals(saved))
            val wasGrounded=world.isGrounded
            val input=Input(jump=tick==28)
            world.tick(input); control.tick(input)
            check(world.encode().contentEquals(control.encode()))
            if(tick>=28) {
                rising=rising || world.verticalVelocity<0.0
                falling=falling || (world.verticalVelocity>0.0 && !world.isGrounded)
                if(!wasGrounded && world.isGrounded) {
                    jumpLandings++
                    val weights=LandingAudio.gains(incoming)
                    check(weights.left in LandingAudio.QUIET_GAIN..1f && weights.left==weights.right)
                }
            }
        }
        check(rising && falling && jumpLandings==1)
        check(world.isGrounded && world.verticalVelocity==0.0)
        check(Sandbox.decode(world.encode()).encode().contentEquals(world.encode()))
    }
}
