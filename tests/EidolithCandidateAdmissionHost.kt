// SPDX-License-Identifier: Apache-2.0
// Compile with the candidate Android SDK variant, then execute this class on the JVM.

package com.shamelessabyss.vesperwake
import com.shamelessabyss.vesperwake.core.WorldSlot
fun main() {
 val good="com.shamelessabyss.vesperwake.preview.eidolithcandidate"
 listOf(WorldSlot.ONE, WorldSlot.TWO, WorldSlot.THREE).forEach {
   check(EidolithCandidateProvider.admits(true,good,29,it))
   check(EidolithCandidateProvider.admits(true,good,37,it))
   check(!EidolithCandidateProvider.admits(false,good,37,it))
   check(!EidolithCandidateProvider.admits(true,good,28,it))
   check(!EidolithCandidateProvider.admits(true,good.removeSuffix(".preview.eidolithcandidate"),37,it))
   check(!EidolithCandidateProvider.admits(true,good.replace("candidate",""),37,it))
 }
 check(!EidolithCandidateProvider.admits(true,good,37,WorldSlot.LEGACY))
 check(!EidolithCandidateProvider.admits(true,good+".shadow",37,WorldSlot.ONE))
 println("EIDOLITH_CANDIDATE_ADMISSION_HOST_PASS assertions=20")
}
