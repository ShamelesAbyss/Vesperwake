package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.security.SecureRandom
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import java.io.File
import java.util.ArrayDeque

class WsiSmoke : Instrumentation() {
    override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); start() }
    private fun status(): String? {
        val root = uiAutomation.rootInActiveWindow ?: return null
        if (root.packageName?.toString() != targetContext.packageName) return null
        val nodes = ArrayDeque<AccessibilityNodeInfo>()
        nodes.add(root)
        var visited = 0
        while (nodes.isNotEmpty() && visited++ < 128) {
            val n = nodes.removeFirst()
            val text = n.text?.toString()
            if (text != null && n.isVisibleToUser && (text.startsWith("Vulkan present") ||
                text.startsWith("Unavailable:") || text.startsWith("Retry:"))) return text
            for (i in 0 until n.childCount.coerceAtMost(15)) n.getChild(i)?.let { nodes.add(it) }
        }
        return null
    }
    private fun visibleFrame(): Boolean {
        val png = uiAutomation.takeScreenshot() ?: return false
        try {
            if (png.width < 100 || png.height < 100) return false
            val center = png.getPixel(png.width/2,png.height/2)
            val r = Color.red(center); val g = Color.green(center); val b = Color.blue(center)
            if (r <= 30 || b <= 65 || b < r+20 || g > r-15) return false
            for (scale in 1..3) for (dx in -1..1) for (dy in -1..1) {
                if (png.getPixel(png.width/2+dx*scale*13,png.height/2+dy*scale*17) != center) return false
            }
            File(targetContext.filesDir,"wsi-preview.png").outputStream().use { out ->
                check(png.compress(Bitmap.CompressFormat.PNG,100,out))
            }
            return true
        } finally { png.recycle() }
    }
    override fun onStart() {
        val response = Bundle()
        try {
            val nonce=java.lang.Long.toUnsignedString(SecureRandom().nextLong(),16).padStart(16,'0')
            val proof=File(targetContext.cacheDir,"wsi-$nonce.png")
            val launch = Intent(targetContext, WsiPreviewActivity::class.java)
                .putExtra("vesper-wsi-qualification",nonce).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runOnMainSync { targetContext.startActivity(launch) }
            var observed: String? = null
            for (attempt in 0 until 90) {
                if(proof.isFile) {
                    val bmp=BitmapFactory.decodeFile(proof.path)
                    if(bmp!=null) {
                        val pixel=bmp.getPixel(bmp.width/2,bmp.height/2)
                        val ok=bmp.width==64 && bmp.height==64 && Color.red(pixel)>30 && Color.blue(pixel)>65
                        bmp.recycle()
                        if(ok) {
                            proof.copyTo(File(targetContext.filesDir,"wsi-texture.png"),overwrite=true)
                            proof.delete()
                            val live=visibleFrame()
                            response.putString("stream",if(live)
                                "\nWSI_VISIBLE_FRAME: WSI present and Android texture and system screenshot qualify\n"
                                else "\nWSI_TEXTURE_PROVEN: WSI present and Android texture qualify; system screenshot unavailable\n")
                            finish(Activity.RESULT_OK,response)
                            return
                        }
                    }
                }
                val next = status()
                if (next != null) observed = next
                if (observed?.startsWith("Unavailable:") == true || observed?.startsWith("Retry:") == true) break
                // System-window inspection aids diagnosis; a fresh texture proof is required.
                SystemClock.sleep(200)
            }
            error("No verified presented frame: ${observed ?: "no preview status"}")
        } catch (failure: Throwable) {
            response.putString("stream","\nWSI_NOT_QUALIFIED: ${failure.stackTraceToString()}\n")
            finish(Activity.RESULT_CANCELED,response)
        }
    }
}
