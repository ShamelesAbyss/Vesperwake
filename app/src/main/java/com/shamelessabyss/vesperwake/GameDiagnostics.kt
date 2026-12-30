// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject

/** Read-only production report. Never exports paths, a seed, player names,
 * coordinates, world state, raw driver data or engineering controls. */
internal object GameDiagnostics {
    fun open(owner:Activity,posture:String,body:String,graphics:String,backend:String,
             back:()->Unit):AlertDialog {
        val vk=runCatching {
            val root=JSONObject(backend)
            root.optJSONObject("lumen") ?: root
        }.getOrNull()
        val rendered=vk?.optBoolean("proven_direct_vulkan",false)==true
        val active=vk?.optString("active_backend","")?.takeIf { it.isNotBlank() }
        val renderer=if(rendered)"Direct Vulkan confirmed" else "Vulkan presentation unconfirmed"
        val version="Vesperwake ${BuildConfig.VERSION_NAME} · code ${BuildConfig.VERSION_CODE}"+
            "\n${BuildConfig.BUILD_FLAVOR_LABEL} · ${BuildConfig.GIT_SHORT_SHA}"+
            if(BuildConfig.FORGE_REVISION.isEmpty())"" else
                "\nEIDOLITH 0.7.0 · PROMETHEUS · ${BuildConfig.FORGE_REVISION.take(12)}"
        val rows=listOf("Installed build" to version,
            "Last Hero motion" to body,
            "Display" to ("${active ?: "Backend unavailable"} · $renderer\n$posture"),
            "Scenery" to graphics,
            "Reading the figures" to "Move along level ground, then pause here. The counts track the Hero poses sent to Vulkan during this surface session. They cannot confirm which pixels appeared on the screen.")
        val copyText=rows.joinToString("\n\n") { it.first+"\n"+it.second }
        fun dp(v:Int)=(owner.resources.displayMetrics.density*v+.5f).toInt()
        val column=LinearLayout(owner).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(18),dp(4),dp(18),dp(10))
        }
        for((name,info) in rows) {
            column.addView(TextView(owner).apply {
                text=name
                FieldworkSkin.heading(this)
                setTextColor(FieldworkSkin.amber)
                setPadding(0,dp(12),0,dp(4))
                if(android.os.Build.VERSION.SDK_INT>=28)isAccessibilityHeading=true
            })
            column.addView(TextView(owner).apply {
                text=info
                setTextColor(FieldworkSkin.body)
                textSize=16f
                setLineSpacing(dp(2).toFloat(),1f)
                setTextIsSelectable(true)
            })
        }
        column.addView(Button(owner).apply {
            text="Copy report"
            isAllCaps=false
            FieldworkSkin.craftButton(this,true)
            setOnClickListener {
                val ok=runCatching {
                    val manager=checkNotNull(owner.getSystemService(ClipboardManager::class.java))
                    manager.setPrimaryClip(ClipData.newPlainText("Vesperwake",copyText))
                }.isSuccess
                text=if(ok)"Report copied" else "Copy unavailable"
                announceForAccessibility(text)
            }
        },LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(14) })
        return FieldworkSkin.builder(owner).setTitle("Game diagnostics")
            .setView(ScrollView(owner).apply { addView(column) })
            .setPositiveButton("Back to pause") { _,_-> back() }.create()
    }
}
