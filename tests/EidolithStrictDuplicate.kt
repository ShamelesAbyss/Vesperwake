// SPDX-License-Identifier: Apache-2.0
import com.shamelessabyss.vesperwake.core.EidolithStrictPresentation
import com.shamelessabyss.vesperwake.core.EidolithStrictPresentation.Backend
import com.shamelessabyss.vesperwake.core.EidolithStrictPresentation.State
import com.shamelessabyss.vesperwake.core.EidolithStrictPresentation.Stop
import com.shamelessabyss.vesperwake.core.EidolithQaEditWitness

fun main() {
    val g=EidolithStrictPresentation()
    check(g.open(1,Backend.VULKAN))
    val first=g.offer()!!
    check(g.queued(first) && !g.discardUnobservedDuplicate(first))
    check(g.observed(first))
    val edit=EidolithQaEditWitness()
    val scope=EidolithQaEditWitness.Scope(1,1,1,1)
    val old=EidolithQaEditWitness.Target(EidolithQaEditWitness.Mode.MINE,0,0,5)
    val fresh=old.copy(x=1)
    edit.bind(scope)
    edit.offered(scope,first.serial,old)
    check(edit.acknowledge(scope,first.serial) && edit.permits(1,old))
    val repeated=g.offer()!!
    check(!g.discardUnobservedDuplicate(repeated) && g.queued(repeated))
    edit.offered(scope,repeated.serial,fresh)
    check(!g.discardUnobservedDuplicate(first) && !edit.discardUnobserved(scope,first.serial))
    check(g.discardUnobservedDuplicate(repeated) && g.state==State.OBSERVED && !g.observed(repeated))
    check(edit.discardUnobserved(scope,repeated.serial) && !edit.permits(1,fresh) && !edit.permits(1,old))
    val next=g.offer()!!
    edit.offered(scope,next.serial,fresh)
    check(g.queued(next) && g.observed(next) && edit.acknowledge(scope,next.serial) && edit.permits(1,fresh))
    val closed=g.offer()!!
    check(g.queued(closed) && g.retire(1,Stop.RESIZE_OR_BACKGROUND))
    check(!g.discardUnobservedDuplicate(closed) && g.finishRetirement(1,true))
    check(g.open(2,Backend.VULKAN) && !g.discardUnobservedDuplicate(closed))
    println("EIDOLITH duplicate logical receipt never promoted to frame/edit evidence")
}
