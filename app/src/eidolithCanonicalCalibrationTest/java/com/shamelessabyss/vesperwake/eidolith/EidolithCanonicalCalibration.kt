// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Activity
import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.os.Bundle
import android.os.Looper
import com.shamelessabyss.vesperwake.EidolithTerrainTileBank
import com.shamelessabyss.vesperwake.SpriteAtlas
import com.shamelessabyss.vesperwake.TerrainSpritePainter
import com.shamelessabyss.vesperwake.core.*
import com.shamelessabyss.vesperwake.verifyEidolithTerrainTileBank
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/** Independent Android software raster oracle; never launches a game or opens a save. */
class EidolithCanonicalCalibration : Instrumentation() {
    private var authorized = false
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        authorized = arguments?.getString("eidolithCanonicalCalibration") == "true"
        start()
    }
    override fun onStart() {
        val result = runCatching {
            check(authorized && targetContext.packageName == "com.shamelessabyss.vesperwake.eidolithstratalab")
            check(Looper.myLooper() !== Looper.getMainLooper())
            val assets = targetContext.assets
            val original = assets.open("prisma/terrain_atlas.png").use { it.readBytes() }
            check(sha(original) == "38d4c4a7b30cdcfa10b338a70564f36a6d6afe8e83eb7ce2e926d9eee86804f3")
            // Existing exact 240-sprite and asymmetric premultiplied RGBA channel proof.
            verifyEidolithTerrainTileBank(assets)
            val bytes = EidolithTerrainTileBank.prepare(assets).pixels()
            val bank = ByteArray(bytes.remaining()).also { bytes.get(it) }
            check(bank.size == 552960)
            validateAlpha(bank)
            val compact = Fixture("compact",960,636,3f,1,6,3,-150f,-102f,
                "de4dc4567203bbb38e82e78baa933b205fb90400d620da5ba5ee1f02198c7736")
            val fold = Fixture("fold-size",2076,2152,2.75f,2,36,18,-144.5f,-134f,
                "3f816f8af29f09242adf7210e79218e4cfb4bdaf5a9c15458fd95625288b8162")
            val folder = File(targetContext.cacheDir,"canonical-edtp-v1")
            check(!folder.exists() || folder.deleteRecursively())
            check(folder.mkdir())
            File(folder,"canonical-finished-srgb-bank.rgba").writeBytes(bank)
            val a = capture(compact,folder,bank)
            val b = capture(fold,folder,bank)
            File(folder,"complete.txt").writeText("canonical-edtp-canvas-v1\n${sha(original)}\n${sha(bank)}\n$a\n$b\n")
            "EIDOLITH_CANONICAL_CANVAS_CAPTURE_PASS: original_art=${sha(original)} bank=${sha(bank)}\n$a\n$b"
        }
        finish(if (result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED, Bundle().apply {
            putString("stream", result.fold({ "\n$it\n" }, { "\nEIDOLITH_CANONICAL_CANVAS_CAPTURE_FAIL: ${it.stackTraceToString()}\n" }))
        })
    }
    private data class Fixture(val name:String,val width:Int,val height:Int,val density:Float,val frame:Long,
        val records:Int,val occupied:Int,val originX:Float,val originY:Float,val packetSha:String)

    private fun capture(f:Fixture, output:File, bank:ByteArray): String {
        val template = context.assets.open("edtp/${f.name}.edtp").use { it.readBytes() }
        check(sha(template) == f.packetSha && template.size == 144 + 152*f.records)
        val g = Sandbox.begin(8L)
        check(g.x == .5 && g.y == 9.0)
        val pitch=max(max(20f*f.density,max(f.width/70f,f.height/50f)),max(f.width/74f,f.height/58f))
        val cols=ceil(f.width/pitch).toInt()+4
        val rows=ceil(f.height/pitch).toInt()+4
        val left=floor(g.x).toInt()-cols/2
        val top=floor(g.y).toInt()-rows/2
        val x=f.width/2f+(left-g.x).toFloat()*pitch
        val y=f.height/2f+(top-g.y).toFloat()*pitch
        check(x == f.originX && y == f.originY)
        val cells = IntArray(cols*rows) { g.tile(left+it%cols,top+it/cols).ordinal }
        val raster=FrameTerrainRaster(g,g.terrainEpoch,left,top,cols,rows,cells)
        val lit=CaveLightWindow().sampleWithRaster(g,left,top,cols,rows,raster)
        val visible=PrismaVisibilityMask(BooleanArray(cells.size){lit.at(left+it%cols,top+it/cols)>0})
        val ore=ByteArray(cells.size){if(cells[it]==Tile.LUMEN.ordinal)
            OreVisibility.appearance(g,lit,left+it%cols,top+it/cols) else OreVisibility.HIDDEN}
        val masked=PrismaTerrainBuffer().prepare(cells,ore)
        val input=ByteBuffer.wrap(template).order(ByteOrder.LITTLE_ENDIAN)
        check(input.int==0x50544445 && input.short.toInt()==1 && input.short.toInt()==144)
        check(List(6){input.long}==listOf(1L,g.terrainEpoch,1L,1L,1L,f.frame))
        check(List(10){input.int}==listOf(f.width,f.height,0,0,f.width,f.height,left,top,cols,rows))
        check(List(3){input.float}==listOf(x,y,pitch) && input.int==f.records)
        input.position(144)
        val scratch=IntArray(64)
        var total=0
        var visibleOccupied=0
        var paddedOccupied=0
        for(cy in Math.floorDiv(top,8)..Math.floorDiv(top+rows-1,8))
            for(cx in Math.floorDiv(left,8)..Math.floorDiv(left+cols-1,8)) {
                PrismaAtlas.chunkDescriptor(masked,cols,rows,left,top,cx,cy,scratch,visible)
                val active=scratch.any { it>=0 }
                if(active) paddedOccupied++
                val tx=(cx*8-left).toFloat(); val ty=(cy*8-top).toFloat()
                val l=(x+tx*pitch).roundToInt(); val r=(x+(tx+8)*pitch).roundToInt()
                val t=(y+ty*pitch).roundToInt(); val b=(y+(ty+8)*pitch).roundToInt()
                if(maxOf(l,0)>=minOf(r,f.width) || maxOf(t,0)>=minOf(b,f.height)) continue
                check(List(6){input.int}==listOf(cx,cy,l,t,r,b))
                check(scratch.all { it in -1..239 && input.short.toInt()==it })
                total++
                if(active) visibleOccupied++
            }
        check(!input.hasRemaining() && total==f.records && visibleOccupied==f.occupied)

        val bitmap=Bitmap.createBitmap(f.width,f.height,Bitmap.Config.ARGB_8888,true,
            ColorSpace.get(ColorSpace.Named.SRGB)).apply { density=Bitmap.DENSITY_NONE }
        try {
            val canvas=Canvas(bitmap)
            check(!canvas.isHardwareAccelerated && bitmap.isPremultiplied && bitmap.colorSpace?.isSrgb==true)
            check(bitmap.rowBytes==f.width*4 && bitmap.byteCount==f.width*f.height*4)
            var witness=""
            SpriteAtlas(targetContext.assets).use { art ->
                TerrainSpritePainter(art).use { painter ->
                    for(draw in 1..16) {
                        bitmap.eraseColor(Color.TRANSPARENT)
                        painter.draw(canvas,masked,cols,rows,left,top,x,y,pitch,1L,visible)
                        check(painter.gpuChunkDraws==0 && painter.bitmapBuilds<=PrismaAtlas.DEFAULT_BITMAP_BUILDS_PER_FRAME)
                        if(painter.bitmapBuilds==0 && painter.directChunkDraws==0 && painter.directTileDraws==0 &&
                            painter.bitmapDraws==paddedOccupied && painter.frameCacheHits==paddedOccupied) {
                            witness="draw=$draw cached=${painter.bitmapDraws} direct=0"
                            break
                        }
                        witness="draw=$draw cached=${painter.bitmapDraws} direct=${painter.directTileDraws} chunks=${painter.directChunkDraws}"
                    }
                    check(witness.endsWith("direct=0")) {
                        "${f.name} default cache never reached complete warmed Canvas base pass: $witness padded=$paddedOccupied"
                    }
                }
            }
            val canvasBytes=ByteBuffer.allocate(bitmap.byteCount)
            bitmap.copyPixelsToBuffer(canvasBytes)
            check(canvasBytes.position()==bitmap.byteCount)
            val rgba=canvasBytes.array()
            validateAlpha(rgba)
            check(rgba[3]==0.toByte()) // sky at top-left in both exact spawn projections
            val rebound=template.copyOf().also { digest(bank).copyInto(it,112) }
            File(output,"${f.name}.edtp").writeBytes(rebound)
            File(output,"${f.name}.expected.rgba").writeBytes(rgba)
            return "${f.name} ${f.width}x${f.height} $witness packet=${sha(rebound)} canvas=${sha(rgba)}"
        } finally { bitmap.recycle() }
    }
    private fun validateAlpha(bytes:ByteArray) {
        var visible=0
        for(i in 0 until bytes.size step 4) {
            val a=bytes[i+3].toInt() and 255
            if(a!=0) visible++
            check((0..2).all { (bytes[i+it].toInt() and 255)<=a })
        }
        check(visible>0)
    }
    private fun digest(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes)
    private fun sha(bytes:ByteArray)=digest(bytes).joinToString("") {"%02x".format(it)}
}
