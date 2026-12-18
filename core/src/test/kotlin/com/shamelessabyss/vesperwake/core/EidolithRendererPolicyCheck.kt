package com.shamelessabyss.vesperwake.core

fun main() {
    val variants = listOf(
        emptyArray<String>(), arrayOf("armeabi-v7a"), arrayOf("x86"), arrayOf("ARM64"),
        arrayOf("arm64-v8a"), arrayOf("x86_64"), arrayOf("x86", "arm64-v8a")
    )
    var cases = 0
    for ((i, abis) in variants.withIndex()) {
        for (debug in listOf(false,true)) for (probe in listOf(false,true)) for (wsi in listOf(false,true)) {
            val actual = EidolithRendererPolicy.select(debug,probe,wsi,abis)
            check(actual.renderer == EidolithRenderer.ANDROID_CANVAS)
            val eligible = debug && i >= 4
            val expected = when {
                eligible && probe && !wsi -> EidolithNativeLab.CAPABILITY_PROBE
                eligible && !probe && wsi -> EidolithNativeLab.SURFACE_ATLAS
                else -> EidolithNativeLab.NONE
            }
            check(actual.nativeLab == expected) { "wrong lab: $debug $probe $wsi ${abis.toList()}" }
            cases++
        }
    }
    checkLiveBackendAdmission()
    println("EIDOLITH_ANDROID_BACKEND_PASS: $cases cases; Canvas remains active; native labs fail closed")
}

private fun checkLiveBackendAdmission() {
    for (flags in 0..7) {
        val gate = EidolithLiveBackendAdmission(flags and 1 != 0, flags and 2 != 0, flags and 4 != 0)
        check(!gate.canUse(null, true))
        val ticket = gate.begin(true)
        check((ticket != null) == (flags == 7))
        check(!gate.canUse(ticket, true)) // an attempted driver init is not proof
    }
    val admission = EidolithLiveBackendAdmission(true, true, true)
    check(admission.begin(false) == null)
    val first = checkNotNull(admission.begin(true))
    check(admission.begin(true) == null)
    check(!admission.complete(first, EidolithLiveBackendAdmission.InitResult.UNAVAILABLE))
    check(!admission.canUse(first, true) && admission.begin(true) == null)
    admission.surfaceChanged()
    val late = checkNotNull(admission.begin(true))
    admission.surfaceChanged()
    val current = checkNotNull(admission.begin(true))
    check(!admission.complete(late, EidolithLiveBackendAdmission.InitResult.EXACT_INTEROP_WITNESS))
    check(admission.complete(current, EidolithLiveBackendAdmission.InitResult.EXACT_INTEROP_WITNESS))
    check(!admission.complete(current, EidolithLiveBackendAdmission.InitResult.EXACT_INTEROP_WITNESS))
    check(admission.canUse(current, true) && !admission.canUse(current, false))
    check(!admission.canUse(late, true))
    admission.revoke(late)
    check(admission.canUse(current, true))
    admission.revoke(current)
    check(!admission.canUse(current, true) && admission.begin(true) == null)
    admission.surfaceChanged()
    val pendingFailure = checkNotNull(admission.begin(true))
    admission.revoke(pendingFailure)
    check(!admission.complete(pendingFailure, EidolithLiveBackendAdmission.InitResult.EXACT_INTEROP_WITNESS))
    check(!admission.canUse(pendingFailure, true))
    println("EIDOLITH_LIVE_BACKEND_ADMISSION_PASS")
}
