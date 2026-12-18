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
import com.shamelessabyss.vesperwake.InstalledLampPainter
import com.shamelessabyss.vesperwake.SpriteAtlas
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/**
 * Offscreen test harness only. A = direct software Canvas order over the sealed
 * original-painter base; B = independently formed base / explicitly composited
 * background + late planes. No Frame, HWUI, SurfaceControl, or game hooks.
 */
class EidolithFrozenLayerOrder : Instrumentation() {
    private var enabled=false
    override fun onCreate(arguments:Bundle?) {
        super.onCreate(arguments)
        enabled=arguments?.getString("eidolithFrozenLayerOrder")=="true"
        start()
    }
    override fun onStart() {
        val result=runCatching {
            check(enabled && targetContext.packageName=="com.shamelessabyss.vesperwake.eidolithstratalab")
            check(Looper.myLooper()!==Looper.getMainLooper())
            verify()
        }
        finish(if(result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED,Bundle().apply {
            putString("stream",result.fold({ "\n$it\n" },{"\nEIDOLITH_FROZEN_LAYER_ORDER_FAIL: ${it.stackTraceToString()}\n"}))
        })
    }

    // Fixture immutable pose: exactly one ARGB premult sRGB texture geometry and
    // one translation + clip for both independent paths, all integer in device pixels.
    private data class FrozenPose(
        val world:Long=1L, val terrainEpoch:Long=0L,
        val visibility:Long=1L, val art:Long=1L, val viewport:Long=1L, val frame:Long=1L,
        val scopeW:Int=960, val scopeH:Int=636, val padX:Int=7, val padY:Int=9,
        val left:Int=8,val top:Int=8,val right:Int=952,val bottom:Int=628,
    ) {
        val outW get()=scopeW+2*padX
        val outH get()=scopeH+2*padY
    }
    private data class Layer(val pose:FrozenPose,val image:Bitmap)
    private val rgba=Paint().apply { isAntiAlias=false; isFilterBitmap=false; isDither=false }
    private val markers=Paint().apply { isAntiAlias=false }
    private fun bitmap(w:Int,h:Int)=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888,true,
        ColorSpace.get(ColorSpace.Named.SRGB)).apply {
        density=Bitmap.DENSITY_NONE
        check(rowBytes==width*4 && isPremultiplied && colorSpace?.isSrgb==true)
    }
    private fun input(file:String)=context.assets.open("edtp-intermediate/$file").use { it.readBytes() }
    private fun readInto(image:Bitmap, data:ByteArray) {
        check(image.byteCount==data.size)
        image.copyPixelsFromBuffer(ByteBuffer.wrap(data))
    }
    private fun bytes(image:Bitmap):ByteArray=ByteBuffer.allocate(image.byteCount).also {
        image.copyPixelsToBuffer(it); check(it.position()==image.byteCount)
    }.array()
    private inline fun pose(canvas:Canvas,p:FrozenPose,draw:()->Unit) {
        check(!canvas.isHardwareAccelerated && canvas.width==p.outW && canvas.height==p.outH)
        val save=canvas.save()
        try {
            canvas.translate(p.padX.toFloat(),p.padY.toFloat())
            check(canvas.clipRect(p.left,p.top,p.right,p.bottom))
            draw()
        } finally { canvas.restoreToCount(save) }
    }
    private fun background(c:Canvas,p:FrozenPose) = pose(c,p) {
        markers.color=0xff162c64.toInt()
        c.drawRect(0f,0f,p.scopeW.toFloat(),p.scopeH.toFloat(),markers)
        markers.color=0xff0a9cad.toInt()
        // Deliberately behind the known transparent AIR hole.
        c.drawRect(90f,94f,104f,108f,markers)
        // Same marker behind opaque terrain, should be hidden.
        c.drawRect(458f,428f,502f,472f,markers)
    }
    private fun foreground(c:Canvas,p:FrozenPose,lamp:InstalledLampPainter,art:SpriteAtlas) = pose(c,p) {
        check(lamp.draw(c,480f,450f,40f))
        art.surveyor(c,0,710f,500f,40f,false)
    }
    private fun fullBase(c:Canvas,p:FrozenPose,base:Bitmap) = pose(c,p) {
        c.drawBitmap(base,0f,0f,rgba)
    }
    private fun assembleBase(c:Canvas,p:FrozenPose,packet:ByteArray,manifest:Map<Int,String>) = pose(c,p) {
        val chunk=bitmap(192,192)
        try {
            val reader=ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN)
            reader.position(144)
            var used=0
            repeat(6) { i ->
                reader.int; reader.int
                val dst=Rect(reader.int,reader.int,reader.int,reader.int)
                val ids=IntArray(64){reader.short.toInt()}
                check(ids.all { it in -1..239 })
                if(ids.any { it>=0 }) {
                    val raw=input("compact.$i.rgba")
                    check(sha(raw)==manifest.getValue(i))
                    readInto(chunk,raw)
                    c.drawBitmap(chunk,Rect(0,0,192,192),dst,rgba)
                    used++
                }
            }
            check(used==3 && !reader.hasRemaining())
        } finally { chunk.recycle() }
    }
    /** Planes already include the identical clip/translation, so merge 1:1 only. */
    private fun composite(target:Bitmap, p:FrozenPose, vararg layers:Layer) {
        check(layers.all { it.pose==p && it.image.width==p.outW && it.image.height==p.outH })
        val canvas=Canvas(target)
        check(!canvas.isHardwareAccelerated)
        layers.forEach { canvas.drawBitmap(it.image,0f,0f,rgba) }
    }
    private fun verify():String {
        val artPins=mapOf("prisma/terrain_atlas.png" to
            "38d4c4a7b30cdcfa10b338a70564f36a6d6afe8e83eb7ce2e926d9eee86804f3",
            "prisma/surveyor_atlas.png" to
            "fa5cbdb70817d36f3af44488cd309be303a6f4261bfa82f083da97bd858e18ba")
        for((name,expected) in artPins) check(sha(targetContext.assets.open(name).use { it.readBytes() })==expected)
        val packet=input("compact.edtp")
        check(packet.size==1056 && sha(packet)=="caddf4af284c54e7bb874e532fb1ce20c18214bb522a8abb4c38aef4239ed7f1")
        val header=ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN)
        check(header.int==0x50544445 && header.short.toInt()==1 && header.short.toInt()==144)
        val p=FrozenPose(header.long,header.long,header.long,header.long,header.long,header.long)
        check(p.world==1L && p.terrainEpoch==0L && p.visibility==1L && p.art==1L && p.viewport==1L && p.frame==1L)
        check(List(6){header.int}==listOf(p.scopeW,p.scopeH,0,0,p.scopeW,p.scopeH))
        check(List(4){header.int}==listOf(-10,2,20,15))
        check(List(3){header.float}==listOf(-150f,-102f,60f) && header.int==6)
        val source=input("compact.expected.rgba")
        check(source.size==p.scopeW*p.scopeH*4 && sha(source)=="55b3026fbaf82350f01462848fe14d2cfe796d23a96c4b380c92088ec7b7561b")
        val manifest=input("manifest.txt").decodeToString().trim().lines()
            .filter { it.startsWith("compact ") && it.split(' ').size==3 }
            .associate { it.split(' ').let { t->t[1].toInt() to t[2] } }
        check(manifest.size==3)
        val base=bitmap(p.scopeW,p.scopeH).apply { readInto(this,source) }
        val allocated=mutableListOf(base)
        fun surface()=bitmap(p.outW,p.outH).also { allocated.add(it) }
        try {
            val background=surface().also { background(Canvas(it),p) }
            val terrain=surface().also { assembleBase(Canvas(it),p,packet,manifest) }
            val lamp=InstalledLampPainter()
            val a0=surface(); val b=surface(); val a1=surface()
            val front=surface(); val negative=surface()
            SpriteAtlas(targetContext.assets).use { art ->
                fun direct(image:Bitmap) {
                    val canvas=Canvas(image)
                    background(canvas,p); fullBase(canvas,p,base); foreground(canvas,p,lamp,art)
                }
                direct(a0)
                foreground(Canvas(front),p,lamp,art)
                composite(b,p,Layer(p,background),Layer(p,terrain),Layer(p,front))
                direct(a1)
            }
            for(wrongPose in listOf(p.copy(terrainEpoch=p.terrainEpoch+1),p.copy(left=p.left+1),p.copy(padX=p.padX+1))) {
                val wrong=runCatching { composite(negative,p,Layer(p,background),Layer(wrongPose,terrain)) }
                check(wrong.isFailure && wrong.exceptionOrNull() is IllegalStateException)
            }
            check(negative.getPixel(96+p.padX,100+p.padY)==0) // rejection was before modifications
            composite(negative,p,Layer(p,background),Layer(p,front),Layer(p,terrain)) // intentionally wrong z
            fun at(bm:Bitmap,x:Int,y:Int)=bm.getPixel(x+p.padX,y+p.padY)
            check(base.getPixel(96,100)==0)
            check(at(a0,96,100)==0xff0a9cad.toInt()) // back color survives AIR
            check(at(a0,480,450)==0xfff2d3a0.toInt() && at(negative,480,450)==base.getPixel(480,450))
            check(at(a0,462,430)==base.getPixel(462,430) && at(a0,462,430)!=0xff0a9cad.toInt())
            check(at(a0,1,1)==0 && at(b,1,1)==0 && at(negative,1,1)==0)
            var actor=0
            for(y in 470 until 530) for(x in 690 until 730) {
                val px=at(front,x,y)
                if((px ushr 24)==255 && px!=base.getPixel(x,y)) {
                    check(at(a0,x,y)==px && at(negative,x,y)==base.getPixel(x,y))
                    actor++
                }
            }
            check(actor>=20) // proof cannot pass on transparent/missing actor
            val first=bytes(a0)
            check(first.contentEquals(bytes(a1))) { "unstable A0/A1 reference" }
            val second=bytes(b)
            val mismatch=first.indices.firstOrNull{first[it]!=second[it]}
            check(mismatch==null) {
                val i=checkNotNull(mismatch)
                "separate-layer Canvas mismatch byte=$i pixel=${i/4%p.outW},${i/4/p.outW} A=${sha(first)} B=${sha(second)}"
            }
            check(!first.contentEquals(bytes(negative)))
            negative.eraseColor(0)
            composite(negative,p,Layer(p,terrain),Layer(p,background),Layer(p,front))
            check(at(negative,462,430)==0xff0a9cad.toInt() && at(a0,462,430)==base.getPixel(462,430))
            check(!first.contentEquals(bytes(negative)))
            return "EIDOLITH_FROZEN_LAYER_ORDER_PASS: ${first.size} exact A0/B/A1 bytes, actorOcclusion=$actor and lamp/AIR/clip/epoch controls; software Canvas only sha=${sha(first)}"
        } finally { allocated.forEach { it.recycle() } }
    }
    private fun sha(raw:ByteArray)=MessageDigest.getInstance("SHA-256").digest(raw).joinToString(""){"%02x".format(it)}
}
