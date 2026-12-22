// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import org.json.JSONObject
import java.nio.ByteBuffer
import java.util.UUID
import java.util.zip.CRC32

/** Opt-in local export via the Android document picker. No save payloads, player names, paths or account IDs. */
internal object RiverReport {
    private val counters=listOf("ticks","terrain_epoch","mossbound_pick","lamps",
        "requests","full","sampled","reused","pans","invalidations","stationary","edit_overlays",
        "light_windows","light_hits","light_patches","light_nodes")

    fun world(session:Long, meta:LongArray, committed:ByteArray?, continental:Boolean,
              wild:IntArray?, plane:ByteArray?, tiles:Int, frameTick:Long):JSONObject {
        check(BuildConfig.NIGHTFALL && session>0 && meta.size==counters.size)
        val o=JSONObject().put("session",session).put("frame_tick",frameTick)
        counters.forEachIndexed { i,key -> if(meta[i]>=0) o.put(key,meta[i]) }
        o.put("family",if(continental) "VPC1" else "VSPR")
        if(BuildConfig.RIVER_REPORT && committed!=null) {
            // Identity only, from the already verified writable slot. No new decoder.
            if(continental) {
                val header=ByteBuffer.wrap(committed)
                check(header.int==0x56504331)
                o.put("format",header.short.toInt()).put("terrain_profile",header.short.toInt())
                o.put("world_id",UUID(header.long,header.long).toString())
                o.put("size",header.get(32).toInt())
            }
            o.put("last_commit_crc32",CRC32().apply { update(committed) }.value)
        }
        wild?.let {
            o.put("visitor",it[1]).put("intent",it[5]).put("wild_revision",it[10])
        }
        if(plane!=null && plane.size==tiles*2) {
            var water=0
            var partial=0
            var reflected=0
            var extended=0
            for(i in 0 until tiles) {
                val light=plane[i+tiles].toInt()
                if((light and 7)!=0) reflected++
                val depth=(light ushr 3) and 15
                if(depth>0) water++
                if(depth in 1..14) partial++
                if((plane[i].toInt() and 255) ushr 3 > 10) extended++
            }
            o.put("flow_cells",water).put("partial_cells",partial)
                .put("reflected_cells",reflected).put("extended_cells",extended)
        }
        return o
    }

    fun freeze(host:String,world:JSONObject):String {
        check(BuildConfig.NIGHTFALL)
        val data=JSONObject(host)
        if(!BuildConfig.RIVER_REPORT) {
            // Keep only the measurements needed to diagnose a stutter.
            data.remove("canvas_diagnostics")
            data.remove("sentinel")
            data.remove("kotlin_timing")
        }
        return data.put("snapshot_stage","pre_picker_immutable")
            .put("game_commit",BuildConfig.FULL_REVISION)
            .put("engine_commit",BuildConfig.FORGE_REVISION)
            .put("manifest_sha256_lf",BuildConfig.FORGE_MANIFEST)
            .put("world",world).toString(2)
    }

    fun document()=Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type="application/json"
        val kind=if(BuildConfig.RIVER_REPORT) "River" else "Gameplay"
        putExtra(Intent.EXTRA_TITLE,"Vesperwake-$kind-${BuildConfig.VERSION_CODE}-${BuildConfig.GIT_SHORT_SHA}-${System.currentTimeMillis()}.json")
    }

    // Require a bounded readback before confirming success. Cloud providers can
    // delay making a file readable. Failure to verify is not proof of deletion.
    fun writeAndVerify(resolver:ContentResolver,uri:Uri,receipt:String):Boolean = runCatching {
        check(BuildConfig.NIGHTFALL && uri.scheme==ContentResolver.SCHEME_CONTENT)
        val bytes=receipt.toByteArray(Charsets.UTF_8)
        check(bytes.size in 1..1_048_576)
        checkNotNull(resolver.openOutputStream(uri,"wt")).use { it.write(bytes); it.flush() }
        val copy=ByteArray(bytes.size)
        java.io.DataInputStream(checkNotNull(resolver.openInputStream(uri))).use {
            it.readFully(copy)
            it.read()==-1 && copy.contentEquals(bytes)
        }
    }.getOrDefault(false)
}
