// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import com.shamelessabyss.vesperwake.core.EidolithStrictStressObservation.Backend
import com.shamelessabyss.vesperwake.core.EidolithStrictStressObservation.Edit
import com.shamelessabyss.vesperwake.core.EidolithStrictStressObservation.Match
import com.shamelessabyss.vesperwake.core.EidolithStrictStressObservation.Scope
import com.shamelessabyss.vesperwake.core.EidolithStrictStressObservation.Retirement
import com.shamelessabyss.vesperwake.core.EidolithStrictStressObservation.Stop

fun main() {
    val x=EidolithStrictStressObservation()
    val vk=Scope(Backend.VULKAN,20,1,1,1)
    val exact=Match.VULKAN_EXACT_RGB
    val normalized=Match.VULKAN_RGBA8_SRGB_IDENTITY_RGB1
    check(!x.observed(vk,1,0,exact,0)&&x.open(vk))
    check(!x.committedEdit(vk,1,1,Edit.MINE))
    check(!x.observed(vk,1,0,exact,1)&&!x.observed(vk,1,0,Match.ANGLE_RGB2,0))
    check(x.observed(vk,1,0,exact,0))
    check(x.committedEdit(vk,1,1,Edit.MINE))
    check(!x.committedEdit(vk,1,1,Edit.MINE))
    check(!x.observed(vk,1,1,normalized,1)&&!x.observed(vk,2,0,normalized,1))
    check(x.observed(vk,2,17_000_000,normalized,1))
    check(!x.committedEdit(vk,1,2,Edit.PLACE))
    check(x.observed(vk,3,1_040_000_000,normalized,0)) // >1s gap, never a frame interval.
    x.interrupt()
    check(!x.committedEdit(vk,3,2,Edit.PLACE))
    val view=vk.copy(viewport=2)
    check(x.viewport(view)&&!x.observed(vk,4,2_000_000_000,exact,0))
    check(x.observed(view,4,2_000_000_000,exact,0))
    check(x.observed(view,5,2_006_000_000,exact,0))
    check(x.committedEdit(view,5,2,Edit.PLACE))
    check(!x.retired(19,Stop.LIFECYCLE_REBIND,Retirement.RELEASED))
    check(!x.retired(20,Stop.BACKEND_FAILURE,Retirement.NOT_ACQUIRED))
    check(x.retired(20,Stop.LIFECYCLE_REBIND,Retirement.RELEASED)&&!x.open(view))
    val angle=view.copy(backend=Backend.GLES_ANGLE,generation=21)
    check(x.open(angle)&&!x.observed(view,6,3_000_000_000,exact,0))
    check(x.observed(angle,1,3_000_000_000,Match.ANGLE_RGB2,2))
    check(x.observed(angle,2,3_050_000_000,Match.ANGLE_RGB2,0))
    check(x.retired(21,Stop.BACKEND_FAILURE,Retirement.UNPROVEN)&&!x.open(view.copy(generation=22)))

    val report=x.localJson()
    check(report.contains("\"lifecycle_rebinds\":1,\"retire_proven\":1,\"retire_unproven\":1"))
    check(report.contains("\"verified_mines\":1,\"verified_placements\":1"))
    check(report.contains("\"VULKAN\":{\"matched_samples\":5,\"intervals\":2,\"observed_interval_ns\":23000000")&&
          report.contains("\"GLES_ANGLE\":{\"matched_samples\":2,\"intervals\":1,\"observed_interval_ns\":50000000"))
    check(report.contains("\"max_accepted_rgb_delta\":1")&&report.contains("\"max_accepted_rgb_delta\":2"))
    check(report.contains("\"unobserved_gaps_over_1s\":1")&&!report.contains("\"world\""))
    val preflight=EidolithStrictStressObservation()
    check(preflight.open(vk) && preflight.retired(20,Stop.BACKEND_FAILURE,Retirement.NOT_ACQUIRED))
    check(preflight.open(angle) && preflight.localJson().contains("\"retire_proven\":0,\"retire_unproven\":0,\"preflight_no_owner\":1"))
    val capped=EidolithStrictStressObservation(1)
    check(capped.open(vk)&&capped.observed(vk,1,0,exact,0)&&capped.observed(vk,2,9,exact,0))
    check(capped.committedEdit(vk,2,1,Edit.MINE)&&capped.localJson().contains("\"sample_cap_reached\":true"))
    println("EIDOLITH_STRESS_OBSERVATION_PASS boundaries match-policy proven edits local export cap")
    println(report)
}
