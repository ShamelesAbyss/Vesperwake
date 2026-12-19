// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/** Managed stress evidence; observe only current, matched and acknowledged QA gameplay. */
class EidolithStrictStressObservation(private val maxSamples:Int=32768) {
    enum class Backend { VULKAN, GLES_ANGLE }
    enum class Match(val backend:Backend,val limit:Int) {
        VULKAN_EXACT_RGB(Backend.VULKAN,0),
        VULKAN_RGBA8_SRGB_IDENTITY_RGB1(Backend.VULKAN,1),
        ANGLE_RGB2(Backend.GLES_ANGLE,2)
    }
    enum class Stop { LIFECYCLE_REBIND, BACKEND_FAILURE, EXIT }
    enum class Retirement { RELEASED, NOT_ACQUIRED, UNPROVEN }
    enum class Edit { MINE, PLACE }
    data class Scope(val backend:Backend,val generation:Long,val world:Long,val viewport:Long,val art:Long)
    private val ceilingsNs=longArrayOf(8_334_000,16_667_000,22_223_000,33_334_000,50_000_000,
        100_000_000,250_000_000,500_000_000,1_000_000_000)
    private class Totals(size:Int) {
        val histogram=IntArray(size)
        var frames=0; var intervals=0; var maxNs=0L; var aggregateNs=0L; var longestNs=0L
        var gapCount=0; var maxDelta=0; var policyBits=0
    }
    private val totals=Array(Backend.entries.size){Totals(ceilingsNs.size)}
    private var scope:Scope?=null
    private var generation=0L
    private var highestSerial=0L
    private var highestEdit=0L
    private var atNs:Long?=null
    private var currentObserved=false
    private var segmentNs=0L
    private var previousLifecycleRetired=false
    private var quarantined=false
    private var count=0
    private var saturated=false
    private var retireProven=0; private var retireUnproven=0; private var notAcquired=0; private var rebinds=0
    private var mines=0; private var placements=0

    init { require(maxSamples in 1..32768) }
    private fun valid(s:Scope)=s.generation>0 && s.world>0 && s.viewport>0 && s.art>0
    private fun split() { atNs=null; segmentNs=0; currentObserved=false }
    // Only pass a scope after the strict gate actually opens a new surface generation.
    @Synchronized fun open(s:Scope):Boolean {
        if(!valid(s)||quarantined||scope!=null||s.generation<=generation)return false
        scope=s;generation=s.generation;highestSerial=0;highestEdit=0;split()
        if(previousLifecycleRetired&&rebinds<32768)rebinds++
        previousLifecycleRetired=false
        return true
    }

    /** Pass only the live viewport update from the same accepted renderer owner. */
    @Synchronized fun viewport(s:Scope):Boolean {
        val old=scope ?: return false
        if(!valid(s)||s.backend!=old.backend||s.generation!=old.generation||
           s.world!=old.world||s.art!=old.art||s.viewport<=old.viewport)return false
        scope=s;split()
        return true
    }

    /** Match and ack are prerequisites, not assertions supplied from a bare queue callback. */
    @Synchronized fun observed(s:Scope,serial:Long,at:Long,match:Match,maxRgbDelta:Int):Boolean {
        if(scope!=s||serial<=highestSerial||at<0||match.backend!=s.backend||maxRgbDelta !in 0..match.limit)
            return false
        val prev=atNs
        if(prev!=null&&at<=prev)return false
        highestSerial=serial
        currentObserved=true
        if(count==maxSamples) { saturated=true; atNs=null; segmentNs=0; return true }
        count++
        val t=totals[s.backend.ordinal]
        t.frames++;t.maxDelta=maxOf(t.maxDelta,maxRgbDelta)
        t.policyBits=t.policyBits or (1 shl match.ordinal)
        if(prev!=null) {
            val ns=at-prev
            if(ns>ceilingsNs.last()) {
                t.gapCount++; segmentNs=0
            } else {
                val bucket=ceilingsNs.indexOfFirst { ns<=it }
                t.histogram[bucket]++; t.intervals++; t.aggregateNs+=ns
                t.maxNs=maxOf(t.maxNs,ns); segmentNs+=ns; t.longestNs=maxOf(t.longestNs,segmentNs)
            }
        }
        atNs=at
        return true
    }

    /** Explicit background/pause or any unverified interval resets timing, not historical counts. */
    @Synchronized fun interrupt()=split()

    /** Call after independently verified, actual worker edit outcome only. No targets leave the caller. */
    @Synchronized fun committedEdit(s:Scope,observedSerial:Long,commitOrdinal:Long,edit:Edit):Boolean {
        if(scope!=s||highestSerial<=0||observedSerial!=highestSerial||commitOrdinal<=highestEdit||
            !currentObserved||mines+placements>=32768)return false
        highestEdit=commitOrdinal
        when(edit) { Edit.MINE -> mines++; Edit.PLACE -> placements++ }
        return true
    }

    /** Record final retirement result, not a queued close or attempted lifecycle transition. */
    @Synchronized fun retired(gen:Long,stop:Stop,proof:Retirement):Boolean {
        if(scope?.generation!=gen || (proof==Retirement.NOT_ACQUIRED && highestSerial>0))return false
        split();scope=null
        previousLifecycleRetired=proof==Retirement.RELEASED && stop==Stop.LIFECYCLE_REBIND
        when(proof) {
            Retirement.RELEASED -> if(retireProven<32768)retireProven++
            Retirement.NOT_ACQUIRED -> if(notAcquired<32768)notAcquired++
            Retirement.UNPROVEN -> { retireUnproven++; quarantined=true }
        }
        return true
    }

    private fun ceiling(t:Totals,p:Int):Long? {
        if(t.intervals==0)return null
        val rank=(t.intervals*p+99)/100
        var sum=0
        for(i in t.histogram.indices) {
            sum+=t.histogram[i]
            if(sum>=rank)return ceilingsNs[i]
        }
        return null
    }

    /** Fixed vocabulary JSON. Explicit local copy/share only; no timestamps, identities or pixels. */
    @Synchronized fun localJson():String=buildString {
        append("""{"schema":"eidolith-gameplay-stress-v1","scope":"Intervals between distinct matched-and-acknowledged gameplay consumer samples; not GPU or panel frame timings or FPS.","sample_cap_reached":""")
        append(saturated)
        append(""","lifecycle_rebinds":""");append(rebinds)
        append(""","retire_proven":""");append(retireProven)
        append(""","retire_unproven":""");append(retireUnproven)
        append(""","preflight_no_owner":""");append(notAcquired)
        append(""","verified_mines":""");append(mines)
        append(""","verified_placements":""");append(placements)
        append(""","per_backend":{""")
        Backend.entries.forEachIndexed { i,b ->
            if(i>0)append(',')
            val t=totals[i]
            append('"');append(b.name);append("""":{"matched_samples":""");append(t.frames)
            append(""","intervals":""");append(t.intervals)
            append(""","observed_interval_ns":""");append(t.aggregateNs)
            append(""","longest_uninterrupted_interval_sum_ns":""");append(t.longestNs)
            append(""","p50_bucket_ceiling_ns":""");append(ceiling(t,50))
            append(""","p95_bucket_ceiling_ns":""");append(ceiling(t,95))
            append(""","p99_bucket_ceiling_ns":""");append(ceiling(t,99))
            append(""","max_interval_ns":""");append(if(t.intervals==0)null else t.maxNs)
            append(""","unobserved_gaps_over_1s":""");append(t.gapCount)
            append(""","max_accepted_rgb_delta":""");append(if(t.frames==0)null else t.maxDelta)
            append(""","policies":[""")
            var comma=false
            Match.entries.forEach { m -> if((t.policyBits and (1 shl m.ordinal))!=0) {
                if(comma)append(',')
                append('"');append(m.name);append('"');comma=true
            } }
            append("]}")
        }
        append("}}")
    }
}
