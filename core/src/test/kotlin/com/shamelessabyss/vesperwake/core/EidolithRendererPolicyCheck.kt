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
    println("EIDOLITH_ANDROID_BACKEND_PASS: $cases cases; Canvas remains active; native labs fail closed")
}
