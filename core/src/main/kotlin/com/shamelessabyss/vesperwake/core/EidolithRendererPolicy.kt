package com.shamelessabyss.vesperwake.core

/** The shipping renderer and a diagnostic Activity have deliberately separate admission. */
enum class EidolithRenderer(val label: String) {
    ANDROID_CANVAS("Android Canvas"),
}

enum class EidolithNativeLab { NONE, CAPABILITY_PROBE, SURFACE_ATLAS }

data class EidolithRendererPolicy(
    val renderer: EidolithRenderer,
    val nativeLab: EidolithNativeLab,
) {
    companion object {
        fun select(debug: Boolean, probe: Boolean, wsi: Boolean, packagedAbis: Array<String>): EidolithRendererPolicy {
            val abiSupported = packagedAbis.any { it == "arm64-v8a" || it == "x86_64" }
            val lab = when {
                !debug || !abiSupported || probe == wsi -> EidolithNativeLab.NONE
                probe -> EidolithNativeLab.CAPABILITY_PROBE
                else -> EidolithNativeLab.SURFACE_ATLAS
            }
            return EidolithRendererPolicy(EidolithRenderer.ANDROID_CANVAS, lab)
        }
    }
}
