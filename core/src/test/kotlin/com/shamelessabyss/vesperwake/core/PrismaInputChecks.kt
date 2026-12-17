package com.shamelessabyss.vesperwake.core

import kotlin.math.abs
import kotlin.math.hypot

/** Parent may call checkPrismaInput() from SandboxChecks, or run this object directly. */
object PrismaInputChecks {
    @JvmStatic fun main(args:Array<String>) { checkPrismaInput() }
}

fun checkPrismaInput() {
    checkGestureJumpLatch()
    checkGestureJumpSticks()
    checkAutomaticStickMining()
    checkPrismaControlDefaults()
    checkGestureJumpReplay()
    println("Prisma input: deliberate upward/diagonal jump, hysteresis, grounded rearm, meaningful Mine-only aim, explicit opt-outs, layouts and v3 replay passed")
}

private fun checkGestureJumpLatch() {
    val jump=GestureJump()
    check(!jump.request(true,0.0))
    check(!jump.request(true,-.59)) { "Small upward drift must not jump" }
    check(jump.request(true,-GestureJump.TRIGGER_THRESHOLD)) { "Threshold edge must jump" }
    repeat(60) { check(!jump.request(it>=30,-1.0)) { "Holding up must not jump again on landing" } }
    check(!jump.request(true,-.26))
    check(!jump.request(true,-1.0)) { "Hysteresis band must not rearm" }
    check(!jump.request(true,-GestureJump.REARM_THRESHOLD))
    check(jump.request(true,-1.0)) { "Lowering to release threshold must rearm" }
    check(!jump.request(true,Double.NaN) && !jump.request(true,Double.NEGATIVE_INFINITY))
    check(!jump.request(true,-2.0))
    check(!jump.request(true,-1.0)) { "Invalid samples must not rearm a held gesture" }
    check(!jump.request(false,0.0))
    check(!jump.request(false,-1.0)) { "No airborne jump" }
    check(!jump.request(true,-1.0)) { "Airborne upward edge must not buffer a landing jump" }
    check(!jump.request(true,1.0))
    check(jump.request(true,-1.0)) { "Downward release must rearm" }
    check(!jump.request(true,-1.0,active=false))
    check(jump.request(true,-1.0)) { "Pointer release must rearm" }
    jump.reset()
    check(jump.request(MobileIntent(moveVerticalAxis=-1.0),grounded=true))
    check(!jump.request(MobileIntent(moveAxis=1.0,aimActive=true,aimY=-1.0),grounded=true))
    check(jump.request(MobileIntent(moveVerticalAxis=-1.0),grounded=true)) {
        "Aim/controller axes must not act as touch jump; neutral touch axis must rearm"
    }
}

private fun checkGestureJumpSticks() {
    for(mirrored in listOf(false,true)) for(fixed in listOf(false,true)) for(gain in listOf(.5,1.0,1.75)) {
        val input=MobileInput()
        input.configure(400.0,300.0,50.0,mirrored=mirrored,fixed=fixed,gain=gain)
        val idle=input.snapshot()
        val mx=idle.moveStick?.originX ?: if(mirrored) 334.0 else 60.0
        val my=idle.moveStick?.originY ?: 222.0
        val ax=idle.aimStick?.originX ?: if(mirrored) 60.0 else 334.0
        val ay=idle.aimStick?.originY ?: 226.0
        check(idle.moveVerticalAxis==0.0 && idle.moveAxis==0.0)
        check(input.down(8,mx,my) && input.down(2,ax,ay))
        check(input.move(2,ax,ay-50.0))
        check(input.snapshot().moveVerticalAxis==0.0 && input.snapshot().aimActive) { "Aim alone cannot jump" }
        check(input.move(8,mx+50.0,my))
        var intent=input.snapshot()
        check(intent.moveAxis>0.0 && intent.moveVerticalAxis==0.0)
        check(!GestureJump().request(intent,true)) { "Horizontal movement must not jump" }
        check(input.move(8,mx+50.0,my-10.0))
        check(!GestureJump().request(input.snapshot(),true)) { "Shallow diagonal must not jump" }
        check(input.move(8,mx,my-8.0))
        check(input.snapshot().moveVerticalAxis==0.0) { "Movement dead zone includes vertical drift" }
        for(dx in listOf(-40.0,0.0,40.0)) {
            check(input.move(8,mx+dx,my-50.0))
            intent=input.snapshot()
            check(intent.moveVerticalAxis<=-GestureJump.TRIGGER_THRESHOLD) { "Up/diagonal must work at every sensitivity" }
            check(GestureJump().request(intent,true))
            check(intent.moveAxis in -1.0..1.0 && intent.moveVerticalAxis in -1.0..1.0)
        }
        check(input.move(8,mx,my+50.0))
        check(input.snapshot().moveVerticalAxis==1.0 && !GestureJump().request(input.snapshot(),true))
        check(input.up(8))
        check(input.snapshot().moveVerticalAxis==0.0 && input.snapshot().aimActive) { "Releasing movement must not release aiming" }
        input.cancel()
        check(input.snapshot().moveVerticalAxis==0.0 && !input.snapshot().aimActive && !input.snapshot().mineRequested)
    }
    // Role ownership survives crossing the screen; vertical signal belongs to MOVE, not physical left.
    val input=MobileInput()
    input.configure(400.0,300.0,50.0)
    check(input.down(21,60.0,230.0) && input.move(21,390.0,0.0))
    check(input.snapshot().moveVerticalAxis<0.0 && input.snapshot().aimStick==null)
    check(!input.move(21,Double.NaN,0.0))
    input.configure(600.0,340.0,60.0)
    check(input.snapshot()==MobileIntent()) { "Resize must cancel vertical movement too" }
}

private fun checkAutomaticStickMining() {
    val input=MobileInput()
    input.configure(400.0,300.0,50.0)
    check(input.down(8,60.0,222.0) && input.down(2,334.0,226.0))
    input.armMining(true,automatic=ControlProfile().autoMine)
    check(!input.snapshot().mineRequested) { "A planted aim thumb must not mine" }
    check(input.move(2,334.0+50.0*(MobileInput.AUTO_MINE_THRESHOLD-.01),226.0))
    check(input.snapshot().aimActive && !input.snapshot().mineRequested) { "Small aim deflection must stay aim-only" }
    check(input.move(2,334.0+50.0*(MobileInput.AUTO_MINE_THRESHOLD+.01),226.0))
    var intent=input.snapshot()
    check(intent.aimActive && intent.mineRequested && intent.moveVerticalAxis==0.0)
    check(abs(hypot(intent.aimX,intent.aimY)-1.0)<1e-12)
    input.armMining(false,automatic=true)
    input.setMineHeld(true)
    check(input.snapshot().aimActive && !input.snapshot().mineRequested) { "Build mode must never auto-mine or auto-place" }
    input.armMining(true,automatic=false)
    check(!input.snapshot().mineRequested) { "Explicit aim-only opt-out must remain honored" }
    input.setMineHeld(true)
    check(input.snapshot().mineRequested) { "Manual Use must still mine in aim-only mode" }
    input.setMineHeld(false)
    check(!input.snapshot().mineRequested)
    input.armMining(true,automatic=true)
    check(!input.snapshot().mineRequested) { "Enabling automatic mode under a held deflection must not mine" }
    repeat(3) { input.armMining(true,automatic=true); check(!input.snapshot().mineRequested) }
    check(input.move(2,334.0,226.0))
    check(!input.snapshot().aimActive && !input.snapshot().mineRequested) { "Neutralizing aim must immediately stop automatic mining" }
    check(input.move(2,380.0,226.0) && input.snapshot().mineRequested)
    input.armMining(false,automatic=true)
    input.armMining(true,automatic=true)
    check(input.snapshot().aimActive && !input.snapshot().mineRequested) { "Build-to-Mine needs neutral or a new aim gesture" }
    check(input.move(2,390.0,226.0) && !input.snapshot().mineRequested) { "Further deflection must not bypass the fence" }
    check(input.up(2) && input.down(2,334.0,226.0) && input.move(2,380.0,226.0))
    check(input.snapshot().mineRequested) { "A released and replanted aim gesture may mine" }
    check(input.up(2))
    check(!input.snapshot().mineRequested && input.snapshot().moveStick!=null)
    input.cancel()
    check(input.down(2,334.0,226.0) && input.move(2,380.0,226.0))
    check(!input.snapshot().mineRequested) { "Cancellation must disarm until mode is republished" }
    input.armMining(true) // Backwards-compatible reducer callers do not implicitly opt in.
    check(!input.snapshot().mineRequested)
    input.setMineHeld(true)
    check(input.snapshot().mineRequested)
    for(mirrored in listOf(false,true)) for(fixed in listOf(false,true)) for(dead in listOf(.05,.18,.50)) {
        val configured=MobileInput()
        configured.configure(400.0,300.0,50.0,mirrored=mirrored,fixed=fixed,deadZone=dead)
        val idle=configured.snapshot()
        val mx=idle.moveStick?.originX ?: if(mirrored) 334.0 else 60.0
        val my=idle.moveStick?.originY ?: 222.0
        val ax=idle.aimStick?.originX ?: if(mirrored) 60.0 else 334.0
        val ay=idle.aimStick?.originY ?: 226.0
        configured.armMining(true,automatic=true)
        check(configured.down(1,mx,my) && configured.move(1,mx,my-50.0))
        check(!configured.snapshot().mineRequested) { "Movement stick must not mine, even when mirrored" }
        check(configured.down(9,ax,ay) && configured.move(9,ax+17.0,ay))
        check(!configured.snapshot().mineRequested)
        check(configured.move(9,ax+40.0,ay))
        intent=configured.snapshot()
        check(intent.mineRequested && intent.moveVerticalAxis==-1.0)
    }
}

private fun checkPrismaControlDefaults() {
    val defaults=ControlProfile().normalized()
    check(defaults.autoMine && defaults.stickJump && !defaults.autoHop)
    val manual=ControlProfile(autoMine=false,stickJump=false,fixed=true,mirrored=true,pinch=false,
        haptics=false,autoHop=true,cameraPeek=true,sizeDp=-1,sensitivity=900).normalized()
    check(!manual.autoMine && !manual.stickJump && manual.fixed && manual.mirrored && !manual.pinch)
    check(!manual.haptics && manual.autoHop && manual.cameraPeek && manual.sizeDp==34 && manual.sensitivity==175)
    check(manual.copy(opacity=100).normalized().let { !it.autoMine && !it.stickJump }) {
        "Changing unrelated settings must preserve old explicit manual preferences"
    }
}

private fun checkGestureJumpReplay() {
    val world=Sandbox.begin(237019)
    repeat(40) { world.tick() }
    val before=world.encode()
    val baseline=Sandbox.decode(before)
    val startY=world.y
    val jump=GestureJump()
    val held=MobileIntent(moveVerticalAxis=-1.0)
    repeat(80) { tick ->
        val requested=jump.request(held,grounded=tick==0 || tick>=40)
        check(requested==(tick==0))
        world.tick(Input(jump=requested))
        baseline.tick(Input(jump=tick==0))
        check(world.encode().contentEquals(baseline.encode())) { "Gesture must use unmodified native jump physics and v3 saves" }
        if(tick==0) check(world.y<startY)
    }
    check(abs(world.y-startY)<.05) { "Held upward stick must land without repeated hops" }
    check(Sandbox.decode(world.encode()).encode().contentEquals(world.encode()))
    check(!jump.request(MobileIntent(),grounded=true))
    check(jump.request(held,grounded=true))
    world.tick(Input(jump=true))
    check(world.y<startY) { "Neutral then upward gesture should jump again after landing" }
}
