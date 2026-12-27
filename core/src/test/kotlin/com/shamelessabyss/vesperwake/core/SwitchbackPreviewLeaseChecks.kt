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
    check(lease.forPreview()==null && lease.poll(10)===queued)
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
    fun admittedAtLimit(drawnTick:Long):SwitchbackPreviewLease.Request {
        val a=lease.arm()
        val frame=checkNotNull(lease.drawn(a,scope,drawnTick,target))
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
    // Wide Android replay. Draw 776, latest frame 779, tap immediately
    // after poll 780. 781 is the first possible opportunity to use it.
    val catchup=lease.arm()
    val sign=checkNotNull(lease.drawn(catchup,scope,776,target))
    check(lease.poll(780)==null)
    val tap=(lease.take(scope,779,sign) as SwitchbackPreviewLease.Use.Queued).request
    check(tap.admittedTick==780L && lease.poll(781)===tap)
    check(lease.commit(tap,scope,781,{target},::place)==SwitchbackPreviewLease.Result.BUILT)
    check(lease.poll(782)==null && committed==3 && lease.blocksOrdinary(scope.aim))
    check(lease.commit(tap,scope,782,{target},::place)==SwitchbackPreviewLease.Result.STALE_OR_MOVED)
    val slow=checkNotNull(lease.drawn(lease.arm(),scope,776,target))
    check(lease.poll(781)==null)
    check(lease.take(scope,779,slow)==SwitchbackPreviewLease.Use.Refused)
    val retry=checkNotNull(lease.drawn(lease.arm(),scope,776,target))
    check(lease.poll(780)==null)
    val queuedLate=(lease.take(scope,779,retry) as SwitchbackPreviewLease.Use.Queued).request
    check(lease.poll(781)===queuedLate && lease.poll(782)===queuedLate)
    check(lease.commit(queuedLate,scope,782,{error("poll renewed a request")},::place)==
        SwitchbackPreviewLease.Result.STALE_OR_MOVED)
    check(committed==3)
    println("SWITCHBACK_LEASE_PASS: exact visible footprint, scope and time fence; one Use, release-to-rearm; no stale or redirected commit")
}
