package com.shamelessabyss.vesperwake.eidolith
import com.shamelessabyss.vesperwake.eidolith.EidolithStrictGameplayState.*
fun main() {
    fun start(g:Long,e:Long,b:Backend = Backend.DIRECT_VULKAN) = Update(g,e,Phase.STARTING,b)
    fun run(g:Long,e:Long,b:Backend = Backend.DIRECT_VULKAN) = Update(g,e,Phase.RUNNING,b)
    fun block(g:Long,e:Long,safe:Boolean) = Update(g,e,Phase.BLOCKED,failure=Failure.NATIVE_FAILURE,retrySafe=safe)
    val gate = EidolithStrictGameplayState()
    val angle = Backend.ANGLE_ON_VULKAN
    check(!gate.accept(run(1,1)) && gate.requestRetry() == null)
    check(gate.accept(start(1,1)))
    check(!gate.accept(run(1,1)) && !gate.accept(run(1,2,angle)))
    check(gate.accept(run(1,2)) && gate.current?.backend == Backend.DIRECT_VULKAN)
    check(!gate.accept(start(1,3,angle)) && !gate.accept(run(2,1,angle)))
    check(gate.accept(start(2,1,angle)) && gate.current?.phase == Phase.STARTING)
    check(!gate.accept(run(1,999)) && !gate.accept(run(2,2)))
    check(gate.accept(run(2,2,angle)) && gate.current?.backend == angle)
    check(gate.accept(block(2,3,false)) && !gate.canRetry)
    check(!gate.accept(run(2,4,angle)))
    check(gate.accept(block(2,4,true)) && gate.canRetry)
    check(gate.requestRetry() == Retry(2,4) && gate.requestRetry() == null)
    check(gate.accept(block(2,5,true)) && !gate.canRetry)
    check(gate.accept(start(3,1)) && !gate.accept(block(2,6,true)))
    check(gate.accept(block(3,2,true)) && gate.requestRetry() == Retry(3,2))
    check(runCatching { Update(4,1,Phase.RUNNING,Backend.DIRECT_VULKAN,retrySafe=true) }.isFailure)
    check(runCatching { Update(4,1,Phase.RUNNING) }.isFailure)
    check(runCatching { Update(4,1,Phase.BLOCKED,Backend.DIRECT_VULKAN,Failure.NATIVE_FAILURE) }.isFailure)
    println("strict overlay: direct/ANGLE handoff, stale and wrong-backend rejection, blockers, retries verified")
}
