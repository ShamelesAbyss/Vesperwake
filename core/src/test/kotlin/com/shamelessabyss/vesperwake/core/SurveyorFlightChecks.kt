package com.shamelessabyss.vesperwake.core

object SurveyorFlightChecks {
    fun run() {
        val world=Sandbox.begin(6)
        val control=Sandbox.begin(6)
        val flight=SurveyorFlight()
        fun advance(input:Input=Input()):SurveyorFlight.Pose {
            val beforeY=world.y
            val beforeGround=world.groundedLastTick
            world.tick(input); control.tick(input)
            val saved=world.encode()
            val pose=flight.observe(world)
            val age=flight.landingAge
            repeat(3) { check(flight.observe(world)==pose && flight.landingAge==age) }
            check(saved.contentEquals(world.encode()) && saved.contentEquals(control.encode()))
            if(pose==SurveyorFlight.Pose.RISE) check(world.y<beforeY && !world.groundedLastTick)
            if(pose==SurveyorFlight.Pose.FALL) check(world.y>beforeY && !world.groundedLastTick)
            if(pose==SurveyorFlight.Pose.LAND && age==0) check(!beforeGround && world.groundedLastTick)
            return pose
        }
        check(flight.observe(world)==SurveyorFlight.Pose.AIR) // initial sample is not landing
        repeat(25) { advance() }
        check(world.groundedLastTick && flight.pose==SurveyorFlight.Pose.NONE)
        repeat(4) { check(advance(Input(move=1))==SurveyorFlight.Pose.NONE) }
        val seen=mutableSetOf<SurveyorFlight.Pose>()
        val landing=mutableListOf<Int>()
        repeat(64) { i ->
            val pose=advance(Input(jump=i==0))
            seen.add(pose)
            if(pose==SurveyorFlight.Pose.LAND) landing.add(flight.landingAge)
            val airborne=!world.groundedLastTick
            val first=when(pose) {
                SurveyorFlight.Pose.RISE->18; SurveyorFlight.Pose.FALL->20
                SurveyorFlight.Pose.LAND->22; SurveyorFlight.Pose.AIR->12
                SurveyorFlight.Pose.NONE->0
            }
            for(tick in longArrayOf(Long.MIN_VALUE,-1,0,3,Long.MAX_VALUE)) {
                check(SurveyorAnimation.frame(tick,false,airborne,false,false,pose,flight.landingAge)==first) { "static mismatch pose=$pose grounded=${world.groundedLastTick} age=${flight.landingAge} first=$first" }
                val moving=SurveyorAnimation.frame(tick,false,airborne,false,true,pose,flight.landingAge)
                check(moving in 0 until PrismaAtlas.SURVEYOR_COUNT)
                if(pose==SurveyorFlight.Pose.LAND) check(moving==22+flight.landingAge/3)
                check(SurveyorAnimation.frame(tick,true,airborne,true,true,pose,flight.landingAge)==PrismaAtlas.animationFrame(SurveyorPose.MINE,tick))
            }
        }
        check(seen.containsAll(listOf(SurveyorFlight.Pose.RISE,SurveyorFlight.Pose.FALL,SurveyorFlight.Pose.LAND)))
        check(landing==listOf(0,1,2,3,4,5))
        for(pose in SurveyorFlight.Pose.entries) {
            check(SurveyorAnimation.flightForContext(pose,true)==pose)
            check(SurveyorAnimation.flightForContext(pose,false)==SurveyorFlight.Pose.NONE)
        }
        val currentLanding=SurveyorAnimation.flightForContext(SurveyorFlight.Pose.LAND,true)
        val staleLanding=SurveyorAnimation.flightForContext(SurveyorFlight.Pose.LAND,false)
        check(SurveyorAnimation.frame(42,false,false,false,false,currentLanding,5)==22)
        check(SurveyorAnimation.frame(42,false,false,false,false,staleLanding,5)==0)
        check(SurveyorAnimation.frame(42,false,true,false,false,staleLanding,5)==12)
        repeat(24) { check(advance()==SurveyorFlight.Pose.NONE) } // no looping recovery
        check(flight.clear()==SurveyorFlight.Pose.NONE && flight.landingAge==0)
        check(flight.observe(world)==SurveyorFlight.Pose.NONE) // grounded baseline, no manufactured landing
        advance(Input(jump=true))
        check(flight.pose==SurveyorFlight.Pose.RISE)
        world.tick(); control.tick(); world.tick(); control.tick()
        check(flight.observe(world)==SurveyorFlight.Pose.AIR && flight.landingAge==0) // skipped ticks
        check(flight.observe(control)==SurveyorFlight.Pose.AIR) // same tick, different identity
        val restored=Sandbox.decode(world.encode())
        check(flight.observe(restored)==SurveyorFlight.Pose.AIR)
        // Exercise signed extremes and rewind without changing the production API or save format.
        val clock=Sandbox::class.java.getDeclaredField("clockTicks").apply { isAccessible=true }
        for(tick in longArrayOf(Long.MAX_VALUE,Long.MIN_VALUE,Long.MIN_VALUE+1,10,9,Long.MAX_VALUE-1,Long.MAX_VALUE)) {
            clock.setLong(restored,tick)
            val before=restored.encode()
            val pose=flight.observe(restored)
            check(pose==SurveyorFlight.Pose.AIR && flight.landingAge==0)
            check(flight.observe(restored)==pose && before.contentEquals(restored.encode()))
        }
        // Reset during actual recovery must not replay it on re-entry.
        val fresh=Sandbox.begin(6)
        flight.clear(); flight.observe(fresh)
        repeat(25) { fresh.tick(); flight.observe(fresh) }
        fresh.tick(Input(jump=true)); flight.observe(fresh)
        var contacts=0
        repeat(64) {
            fresh.tick(); flight.observe(fresh)
            if(flight.pose==SurveyorFlight.Pose.LAND && flight.landingAge==3) {
                contacts++
                flight.clear()
                check(flight.observe(fresh)==SurveyorFlight.Pose.NONE)
            }
        }
        check(contacts==1)
        fresh.tick(Input(jump=true)); flight.observe(fresh)
        var canceled=false
        repeat(64) {
            fresh.tick(); flight.observe(fresh)
            if(!canceled && flight.pose==SurveyorFlight.Pose.LAND && flight.landingAge==3) {
                fresh.tick(Input(jump=true))
                val saved=fresh.encode()
                check(flight.observe(fresh)==SurveyorFlight.Pose.RISE && flight.landingAge==0)
                check(saved.contentEquals(fresh.encode()))
                canceled=true
            }
        }
        check(canceled)
        // Remove actual reachable support during recovery: the next completed
        // downward step is FALL, even though the six-tick window has time left.
        fresh.tick(Input(jump=true)); flight.observe(fresh)
        var unsupported=false
        repeat(64) {
            fresh.tick(); flight.observe(fresh)
            if(!unsupported && flight.pose==SurveyorFlight.Pose.LAND && flight.landingAge==3) {
                val col=kotlin.math.floor(fresh.x).toInt()
                val row=kotlin.math.floor(fresh.y+.76).toInt()
                check(fresh.mine(col,row))
                fresh.tick()
                check(!fresh.groundedLastTick && !fresh.isGrounded)
                val saved=fresh.encode()
                check(flight.observe(fresh)==SurveyorFlight.Pose.FALL && flight.landingAge==0)
                check(saved.contentEquals(fresh.encode()))
                unsupported=true
            }
        }
        check(unsupported)
        println("SURVEYOR_FLIGHT_PASS: seed 6 walk/rise/fall/six-tick one-shot land, exact saves, repeated ticks, clear/world switch/gaps/rewind/extremes, static poses and mining priority")
    }
}
