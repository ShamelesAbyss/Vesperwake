package com.shamelessabyss.vesperwake.core

fun checkSwitchbackPreviewLease() {
    val lease=SwitchbackPreviewLease()
    val scope=SwitchbackPreviewLease.Scope(1,2,3,4,5)
    val moved=scope.copy(aim=6)
    val target=SwitchbackPreviewLease.Footprint(2,21,-1)
    val other=target.copy(direction=1)
    check(lease.take(scope,10,null)==SwitchbackPreviewLease.Use.NotArmed)
    val arm=lease.arm()
    check(lease.isEngaged() && lease.forPreview()===arm)
    check(lease.take(scope,10,null)==SwitchbackPreviewLease.Use.Refused)
    val stamp=checkNotNull(lease.drawn(arm,scope,10,target))
    check(lease.drawn(arm,scope,-1,target)==null)
    check(lease.take(scope,9,stamp)==SwitchbackPreviewLease.Use.Refused)
    check(lease.take(scope,15,stamp)==SwitchbackPreviewLease.Use.Refused)
    for(diff in listOf(scope.copy(controls=9),scope.copy(mode=9),scope.copy(viewport=9),scope.copy(menu=9),moved))
        check(lease.take(diff,10,stamp)==SwitchbackPreviewLease.Use.Refused)
    val queued=(lease.take(scope,11,stamp) as SwitchbackPreviewLease.Use.Queued).request
    check(lease.forPreview()==null && lease.pollWorker(11){ scope }===queued)
    check(lease.take(scope,11,stamp)==SwitchbackPreviewLease.Use.Refused)
    var committed=0
    fun place(footprint:SwitchbackPreviewLease.Footprint):Boolean {
        check(footprint==target); committed++; return true
    }
    check(lease.commit(queued,scope,12,{ other },::place)==SwitchbackPreviewLease.Result.STALE_OR_MOVED)
    check(!lease.isEngaged() && committed==0)
    check(lease.commit(queued,scope,12,{ target },::place)==SwitchbackPreviewLease.Result.STALE_OR_MOVED)
    fun ready(tick:Long):SwitchbackPreviewLease.Request {
        val a=lease.arm()
        val drawn=checkNotNull(lease.drawn(a,scope,tick,target))
        return (lease.take(scope,tick,drawn) as SwitchbackPreviewLease.Use.Queued).request
    }
    val expired=ready(20)
    check(lease.commit(expired,scope,25,{ error("expired reticle") },::place)==SwitchbackPreviewLease.Result.STALE_OR_MOVED)
    val reshaped=ready(30)
    check(lease.commit(reshaped,moved,31,{ error("redrawn controls") },::place)==SwitchbackPreviewLease.Result.STALE_OR_MOVED)
    val abandoned=ready(40)
    lease.clear()
    check(lease.commit(abandoned,scope,41,{ error("discarded request") },::place)==SwitchbackPreviewLease.Result.STALE_OR_MOVED)
    val superseded=ready(50)
    val before=lease.arm()
    val prior=checkNotNull(lease.drawn(before,scope,51,target))
    check(lease.commit(superseded,scope,51,{ error("prior arm") },::place)==SwitchbackPreviewLease.Result.STALE_OR_MOVED)
    val replacement=lease.arm()
    check(lease.take(scope,51,prior)==SwitchbackPreviewLease.Use.Refused)
    check(lease.drawn(before,scope,51,target)==null && lease.forPreview()===replacement)
    val rejected=ready(60)
    check(lease.commit(rejected,scope,60,{ target },{ false })==SwitchbackPreviewLease.Result.REJECTED)
    check(!lease.isEngaged())
    val good=ready(70)
    check(lease.commit(good,scope,74,{ target },::place)==SwitchbackPreviewLease.Result.BUILT)
    check(committed==1 && !lease.isEngaged())
    check(lease.blocksOrdinary(scope.aim) && !lease.blocksOrdinary(moved.aim))
    check(lease.take(scope,74,null)==SwitchbackPreviewLease.Use.Refused)
    check(lease.take(moved,74,null)==SwitchbackPreviewLease.Use.NotArmed)
    lease.clear()
    check(!lease.blocksOrdinary(scope.aim))
    check(lease.commit(good,scope,74,{ target },::place)==SwitchbackPreviewLease.Result.STALE_OR_MOVED)
    check(committed==1)
    fun admittedAtLimit(drawnTick:Long,emptyPoll:Long?=null,pollScope:SwitchbackPreviewLease.Scope=scope):
        SwitchbackPreviewLease.Request {
        val a=lease.arm()
        val frame=checkNotNull(lease.drawn(a,scope,drawnTick,target))
        if(emptyPoll!=null) check(lease.pollWorker(emptyPoll){ pollScope }==null)
        return (lease.take(scope,drawnTick+SwitchbackPreviewLease.MAX_DRAW_AGE,frame)
            as SwitchbackPreviewLease.Use.Queued).request
    }
    val lastValid=admittedAtLimit(80)
    check(lease.commit(lastValid,scope,85,{ target },::place)==SwitchbackPreviewLease.Result.BUILT)
    check(committed==2)
    val late=admittedAtLimit(90)
    check(lease.commit(late,scope,96,{ error("not the next world tick") },::place)==
        SwitchbackPreviewLease.Result.STALE_OR_MOVED)
    val remapped=admittedAtLimit(100)
    check(lease.commit(remapped,moved,105,{ error("scope changed") },::place)==
        SwitchbackPreviewLease.Result.STALE_OR_MOVED)
    val movedFootprint=admittedAtLimit(110)
    check(lease.commit(movedFootprint,scope,115,{ other },::place)==
        SwitchbackPreviewLease.Result.STALE_OR_MOVED)
    val olderWorld=admittedAtLimit(120)
    check(lease.commit(olderWorld,scope,123,{ error("world clock precedes admission") },::place)==
        SwitchbackPreviewLease.Result.STALE_OR_MOVED)
    check(committed==2)

    // Exact emulator race: draw=1039, published UI admission=1043, worker
    // already polled empty at 1044 before publishing, next real poll=1045.
    val unpublished=admittedAtLimit(1039,1044)
    check(lease.pollWorker(1045){ scope }===unpublished)
    check(lease.commit(unpublished,scope,1045,{ target },::place)==SwitchbackPreviewLease.Result.BUILT)
    val queuedFirst=admittedAtLimit(1100)
    check(lease.pollWorker(1105){ scope }===queuedFirst)
    check(lease.commit(queuedFirst,scope,1106,{ error("queued poll is not an empty witness") },::place)==
        SwitchbackPreviewLease.Result.STALE_OR_MOVED)
    val otherScope=admittedAtLimit(1200,1205,moved)
    check(lease.commit(otherScope,scope,1206,{ error("other scope cannot witness a miss") },::place)==
        SwitchbackPreviewLease.Result.STALE_OR_MOVED)
    val delayed=admittedAtLimit(1300,1305)
    check(lease.commit(delayed,scope,1307,{ error("unpublished poll cannot grant +3") },::place)==
        SwitchbackPreviewLease.Result.STALE_OR_MOVED)
    val targetChanged=admittedAtLimit(1400,1405)
    check(lease.commit(targetChanged,scope,1406,{ other },::place)==SwitchbackPreviewLease.Result.STALE_OR_MOVED)
    val changedScope=admittedAtLimit(1500,1505)
    check(lease.commit(changedScope,scope.copy(controls=9),1506,{ error("controls changed") },::place)==
        SwitchbackPreviewLease.Result.STALE_OR_MOVED)
    val terrainChanged=admittedAtLimit(1600,1605)
    check(lease.commit(terrainChanged,scope,1606,{ target },{ false })==SwitchbackPreviewLease.Result.REJECTED)
    val retired=lease.arm()
    check(lease.drawn(retired,scope,1700,target)!=null && lease.pollWorker(1705){ scope }==null)
    val rearmed=admittedAtLimit(1700)
    check(lease.commit(rearmed,scope,1706,{ error("prior arm witness") },::place)==
        SwitchbackPreviewLease.Result.STALE_OR_MOVED)
    val guard=lease.arm()
    val stale=checkNotNull(lease.drawn(guard,scope,1800,target))
    check(lease.pollWorker(1806){ scope }==null)
    check(lease.take(scope,1805,stale)==SwitchbackPreviewLease.Use.Refused)
    check(committed==3)

    checkSwitchbackWitnessRetirement()
    println("SWITCHBACK_LEASE_PASS: exact visible footprint, scope and time fence; one Use, release-to-rearm; no stale or redirected commit")
}

/** Host interleavings only. These revisions model Field gates, not physical Fold or focus events. */
private fun checkSwitchbackWitnessRetirement() {
    val original=SwitchbackPreviewLease.Scope(13,21,34,55,89)
    val foldRoundTrip=original.copy(controls=14,viewport=36,aim=90)
    val refocus=original.copy(controls=14,aim=90)
    val menuRoundTrip=original.copy(menu=57)
    val edit=original.copy(mode=22)
    val footprint=SwitchbackPreviewLease.Footprint(2,21,-1)
    fun draft(lease:SwitchbackPreviewLease,scope:SwitchbackPreviewLease.Scope=original) =
        checkNotNull(lease.drawn(lease.arm(),scope,100,footprint))
    fun queued(lease:SwitchbackPreviewLease,stamp:SwitchbackPreviewLease.Drawn) =
        (lease.take(stamp.scope,104,stamp) as SwitchbackPreviewLease.Use.Queued).request
    fun refuse(lease:SwitchbackPreviewLease,request:SwitchbackPreviewLease.Request,
        scope:SwitchbackPreviewLease.Scope=original) {
        check(lease.commit(request,scope,106,{ error("retired preview read the target") },
            { error("retired preview mutated world") })==SwitchbackPreviewLease.Result.STALE_OR_MOVED)
    }

    for (scope in listOf(edit,menuRoundTrip,refocus,foldRoundTrip)) {
        val lease=SwitchbackPreviewLease()
        val stamp=draft(lease)
        check(lease.pollWorker(105){ original }==null)
        val request=queued(lease,stamp)
        check(lease.pollWorker(106){ scope }===request)
        refuse(lease,request,scope)
    }

    val oldField=SwitchbackPreviewLease()
    val oldStamp=draft(oldField)
    check(oldField.pollWorker(105){ original }==null)
    val oldRequest=queued(oldField,oldStamp)
    check(oldField.pollWorker(106){ original }===oldRequest)
    oldField.clear() // cancellation can occur between dequeue and commit
    refuse(oldField,oldRequest)
    check(oldField.pollWorker(106){ error("cleared arm read scope") }==null)

    for (current in listOf(oldField,SwitchbackPreviewLease())) {
        // Rearmed or recreated Field, intentionally colliding counters and footprint.
        val newStamp=draft(current)
        check(current.take(original,104,oldStamp)==SwitchbackPreviewLease.Use.Refused)
        val newRequest=queued(current,newStamp)
        refuse(current,oldRequest)
        check(current.pollWorker(106){ error("queued poll read scope") }===newRequest)
        refuse(current,newRequest)
    }

    // After retirement, a fresh same-arm empty poll still makes the edge usable.
    val current=draft(oldField,foldRoundTrip)
    check(oldField.pollWorker(105){ foldRoundTrip }==null)
    val request=queued(oldField,current)
    check(oldField.pollWorker(106){ foldRoundTrip }===request)
    var builds=0
    check(oldField.commit(request,foldRoundTrip,106,{ footprint },{
        check(it==footprint)
        builds++
        true
    })==SwitchbackPreviewLease.Result.BUILT)
    refuse(oldField,request,foldRoundTrip)
    check(builds==1)
}
