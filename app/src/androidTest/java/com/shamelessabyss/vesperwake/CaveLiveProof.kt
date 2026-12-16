package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Color
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import com.shamelessabyss.vesperwake.core.Biome
import com.shamelessabyss.vesperwake.core.CaveStrata
import com.shamelessabyss.vesperwake.core.WorldSlot
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.round

internal fun Instrumentation.qualifyCurrentCavePixels(launchAndFocus:()->Unit,
                                                     checkpoint:(String)->Unit) {
    fun prop(name:String):String=ParcelFileDescriptor.AutoCloseInputStream(
        uiAutomation.executeShellCommand("getprop $name")).use {it.readBytes().decodeToString().trim()}
    check(BuildConfig.DEBUG && targetContext.packageName=="com.shamelessabyss.vesperwake" &&
        (prop("ro.kernel.qemu")=="1" || prop("ro.boot.qemu")=="1")) {
        "Cave pixels require standard DEBUG on a disposable QEMU emulator"
    }
    val slot=WorldSlot.TWO
    val prefs=targetContext.getSharedPreferences("vesper_worlds_v1",0)
    val folder=targetContext.filesDir
    check(!prefs.contains("active") && checkNotNull(folder.list()).none { base ->
        WorldSlot.entries.any { base.startsWith(it.basename) }
    }) { "Cave pixels require fresh disposable app data" }
    val bytes=qualifyCavePixelFixture()
    FileChannel.open(File(folder,slot.basename).toPath(),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE).use {
        val source=ByteBuffer.wrap(bytes)
        while(source.hasRemaining()) check(it.write(source)>0)
        it.force(true)
    }
    check(prefs.edit().putString("active",slot.name).commit())
    val sensor=AtomicReference<CavePixelFrame>()
    CaveFrameProbe.attach(sensor)
    try {
        launchAndFocus()
        fun good(p:CavePixelFrame)=p.upper==0 && p.lower==0 && p.playerLit==2 &&
            abs(p.centerX-13.5)<.01 && abs(p.centerY-28.28)<.04
        var current:CavePixelFrame?=null
        for(i in 0 until 75) {
            val sampled=sensor.get()
            if(sampled!=null && good(sampled)) {current=sampled;break}
            SystemClock.sleep(75L)
        }
        val frame=checkNotNull(current) { "No qualifying current raster: ${sensor.get()}" }
        val image=checkNotNull(uiAutomation.takeScreenshot())
        try {
            val after=checkNotNull(sensor.get())
            check(good(after) && frame.unit==after.unit && frame.midX==after.midX && frame.midY==after.midY &&
                frame.originX==after.originX && frame.originY==after.originY &&
                abs(frame.centerX-after.centerX)<.01 && abs(frame.centerY-after.centerY)<.01)
            val upper=CaveStrata.color(Biome.LANTERNFEN,1)
            val lower=CaveStrata.color(Biome.LANTERNFEN,2)
            fun blend(channel:Int,glow:Int):Int {
                val alpha=17*frame.playerLit
                return (channel*(255-alpha)+glow*alpha+127)/255
            }
            val lit=Color.rgb(blend((lower shr 16) and 255,0x9b),
                blend((lower shr 8) and 255,0x5c),blend(lower and 255,0xe9))
            check(upper!=lower && lower!=lit)
            fun same(a:Int,b:Int)=(16 downTo 0 step 8).all {abs((a shr it and 255)-(b shr it and 255))<=3}
            fun witness(label:String,x:Int,y:Int,want:Int) {
                val sx=round(frame.originX+frame.midX+(x+.5-frame.centerX)*frame.unit).toInt()
                val sy=round(frame.originY+frame.midY+(y+.5-frame.centerY)*frame.unit).toInt()
                check(sx in 1 until image.width-1 && sy in 1 until image.height-1)
                var matches=0
                for(dy in -1..1) for(dx in -1..1) if(same(image.getPixel(sx+dx,sy+dy),want)) matches++
                val found=image.getPixel(sx,sy)
                check(matches>=8 && same(found,want)) {
                    "$label pixel ${found.toUInt().toString(16)} vs ${want.toUInt().toString(16)}; $matches/9 fit"
                }
                checkpoint("cave-$label-${found.toUInt().toString(16)}-$matches-of-9")
            }
            witness("upper-air",CaveFrameProbe.UPPER_X,CaveFrameProbe.UPPER_Y,upper)
            witness("lower-air",CaveFrameProbe.LOWER_X,CaveFrameProbe.LOWER_Y,lower)
            witness("player-lit-lower-air",CaveFrameProbe.LIT_X,CaveFrameProbe.LIT_Y,lit)
            // Actual composited screenshot, published only after every numeric pixel assertion.
            File(folder,"genesis-cave-actual.png").outputStream().use {
                check(image.compress(Bitmap.CompressFormat.PNG,100,it))
            }
        } finally { image.recycle() }
    } finally { CaveFrameProbe.detach(sensor) }
}
