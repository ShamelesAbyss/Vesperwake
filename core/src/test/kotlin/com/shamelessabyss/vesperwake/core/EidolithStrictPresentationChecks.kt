// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

fun main() {
    val gate=EidolithStrictPresentation()
    val vk=EidolithStrictPresentation.Backend.VULKAN
    val angle=EidolithStrictPresentation.Backend.GLES_ANGLE
    check(!gate.open(1,angle)&&gate.open(1,vk))
    val a=checkNotNull(gate.offer())
    check(gate.offer()==null&&!gate.observed(a)&&gate.queued(a)&&!gate.queued(a))
    check(gate.state==EidolithStrictPresentation.State.QUEUED_UNOBSERVED&&!gate.open(2,angle))
    check(gate.observed(a)&&!gate.observed(a))
    val b=checkNotNull(gate.offer())
    check(gate.retire(1,EidolithStrictPresentation.Stop.RESIZE_OR_BACKGROUND))
    check(!gate.queued(b)&&!gate.observed(b)&&!gate.open(2,angle))
    check(gate.finishRetirement(1,true)&&!gate.open(2,angle)&&gate.open(2,vk))
    check(!gate.observed(a)&&!gate.finishRetirement(1,true))
    check(gate.retire(2,EidolithStrictPresentation.Stop.FAILED)&&!gate.open(3,angle))
    check(gate.finishRetirement(2,true)&&!gate.open(2,angle)&&gate.open(3,angle))
    val c=checkNotNull(gate.offer())
    check(!gate.queued(b)&&gate.queued(c)&&gate.observed(c))
    check(gate.retire(3,EidolithStrictPresentation.Stop.RESIZE_OR_BACKGROUND)&&gate.finishRetirement(3,true))
    check(!gate.open(4,vk)&&gate.open(4,angle))
    check(gate.retire(4,EidolithStrictPresentation.Stop.FAILED)&&gate.finishRetirement(4,false))
    check(!gate.open(5,angle)&&!gate.open(5,vk))
    println("EIDOLITH_STRICT_PRESENTATION_PASS")
}
