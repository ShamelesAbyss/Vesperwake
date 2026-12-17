package com.shamelessabyss.vesperwake

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.widget.Toast
import com.shamelessabyss.vesperwake.core.EidolithNativeLab
import com.shamelessabyss.vesperwake.core.EidolithRendererPolicy

internal object EidolithAndroidRenderer {
    val policy = EidolithRendererPolicy.select(
        BuildConfig.DEBUG, BuildConfig.VULKAN_PROBE, BuildConfig.WSI_PREVIEW, Build.SUPPORTED_ABIS
    )

    /** Opens only the isolated diagnostic Activity, never the live game framebuffer. */
    fun openSurfaceLab(activity: Activity, strata: Boolean = false) {
        if (policy.nativeLab != EidolithNativeLab.SURFACE_ATLAS) return
        val intent = Intent().setClassName(
            activity.packageName, "com.shamelessabyss.vesperwake.WsiPreviewActivity"
        ).putExtra("vesper-wsi-atlas", true)
            .putExtra("vesper-wsi-strata", strata)
        try {
            activity.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            unavailable(activity)
        } catch (_: SecurityException) {
            unavailable(activity)
        }
    }

    private fun unavailable(activity: Activity) {
        Toast.makeText(activity, "Vulkan lab unavailable. Canvas remains active.", Toast.LENGTH_SHORT).show()
    }
}
