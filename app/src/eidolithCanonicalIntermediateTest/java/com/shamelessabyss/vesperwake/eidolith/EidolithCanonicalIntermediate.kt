// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Activity
import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.Paint
import android.graphics.Rect
import android.os.Bundle
import android.os.Looper
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/** Test only: replay canonical origin-zero chunk bytes through Android's ordinary software Canvas. */
class EidolithCanonicalIntermediate : Instrumentation() {
    private var authorized=false
    override fun onCreate(arguments:Bundle?) {
        super.onCreate(arguments)
        authorized=arguments?.getString("eidolithCanonicalIntermediate")=="true"
        start()
    }
    override fun onStart() {
        val result=runCatching {
            check(authorized && targetContext.packageName=="com.shamelessabyss.vesperwake.eidolithstratalab")
            check(Looper.myLooper()!==Looper.getMainLooper())
            val expected=mapOf(
                "compact" to Case(960,636,6,3,
                    "caddf4af284c54e7bb874e532fb1ce20c18214bb522a8abb4c38aef4239ed7f1",
                    "55b3026fbaf82350f01462848fe14d2cfe796d23a96c4b380c92088ec7b7561b"),
                "fold-size" to Case(2076,2152,36,18,
                    "21c2286ed9680aa5ded07d2a4f4b80f417866c48ae7696f9cd1b59199568512d",
                    "eeb72d769b7550f54121f634f844bfdf5a1d7fa0b2b8c42d98d8b057d2468fe6"),
            )
            val a=capture("compact",expected.getValue("compact"))
            val b=capture("fold-size",expected.getValue("fold-size"))
            "EIDOLITH_ORIGIN_ZERO_CANVAS_PASS: no GPU, HWUI, AHB, production timing or direct presenter proof\n$a\n$b"
        }
        finish(if(result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED,Bundle().apply {
            putString("stream",result.fold({"\n$it\n"},{"\nEIDOLITH_ORIGIN_ZERO_CANVAS_FAIL: ${it.stackTraceToString()}\n"}))
        })
    }
    private data class Case(val w:Int,val h:Int,val records:Int,val occupied:Int,val packetSha:String,val canvasSha:String)
    private fun input(name:String)=context.assets.open("edtp-intermediate/$name").use { it.readBytes() }
    private fun argb(w:Int,h:Int)=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888,true,
        ColorSpace.get(ColorSpace.Named.SRGB)).apply { density=Bitmap.DENSITY_NONE }
    private fun capture(name:String,e:Case):String {
        val prior=input("$name.expected.rgba")
        check(prior.size==e.w*e.h*4 && sha(prior)==e.canvasSha)
        val packet=input("$name.edtp")
        check(packet.size==144+e.records*152 && sha(packet)==e.packetSha)
        val manifest=input("manifest.txt").decodeToString().trim().lines()
        check(manifest.first { it.startsWith("$name ${e.w} ") } ==
            "$name ${e.w} ${e.h} ${e.records} ${e.occupied} ${e.packetSha} ${e.canvasSha}")
        val checks=manifest.filter { it.startsWith("$name ") && it.split(' ').size==3 }
            .associate { it.split(' ').let { t -> t[1].toInt() to t[2] } }
        check(checks.size==e.occupied)
        val bin=ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN)
        check(bin.int==0x50544445 && bin.short.toInt()==1 && bin.short.toInt()==144)
        bin.position(56)
        check(List(6){bin.int}==listOf(e.w,e.h,0,0,e.w,e.h))
        bin.position(144)
        val target=argb(e.w,e.h)
        val source=argb(192,192) // one reusable *software* process-local scratch
        try {
            check(source.rowBytes==192*4 && target.rowBytes==e.w*4)
            check(source.isPremultiplied && target.isPremultiplied)
            val canvas=Canvas(target)
            check(!canvas.isHardwareAccelerated)
            val paint=Paint().apply { isAntiAlias=false; isFilterBitmap=false; isDither=false }
            val src=Rect(0,0,192,192)
            val visited=mutableSetOf<Int>()
            repeat(e.records) { i ->
                bin.int; bin.int // exact chunk coordinates already sealed with packet digest
                val dst=Rect(bin.int,bin.int,bin.int,bin.int)
                check(dst.width()>0 && dst.height()>0 && Rect.intersects(dst,Rect(0,0,e.w,e.h)))
                val ids=IntArray(64){bin.short.toInt()}
                check(ids.all { it in -1..239 })
                if(ids.all { it==-1 }) return@repeat
                val raw=input("$name.$i.rgba")
                check(raw.size==192*192*4 && sha(raw)==checks.getValue(i) && visited.add(i))
                source.copyPixelsFromBuffer(ByteBuffer.wrap(raw))
                // Standard Canvas drawBitmap route with exact same source origin, Paint and
                // destination footprint as TerrainSpritePainter. No nonzero atlas crop.
                canvas.drawBitmap(source,src,dst,paint)
            }
            check(!bin.hasRemaining() && visited.size==e.occupied)
            val result=ByteBuffer.allocate(prior.size)
            target.copyPixelsToBuffer(result)
            val actual=result.array()
            val first=actual.indices.firstOrNull { actual[it]!=prior[it] }
            check(first==null) {
                val i=checkNotNull(first)
                "$name origin-zero Canvas mismatch byte=$i x=${i/4%e.w} y=${i/4/e.w} expectedSha=${e.canvasSha} gotSha=${sha(actual)}"
            }
            return "$name bytes=${actual.size} chunks=${visited.size} src=(0,0,192,192) sha=${sha(actual)}"
        } finally { source.recycle(); target.recycle() }
    }
    private fun sha(b:ByteArray)=MessageDigest.getInstance("SHA-256").digest(b).joinToString("") {"%02x".format(it)}
}
