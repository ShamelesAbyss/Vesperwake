package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.shamelessabyss.vesperwake.core.BiomeSkyline
import com.shamelessabyss.vesperwake.core.SkylineRidgeProfile
import kotlin.math.sin

/** Original backdrop only: no collision/harvest promises, no per-frame path generation. */
internal class SkylinePainter {
    private val ridges=Array(SkylineRidgeProfile.LAYERS){Path()}
    private val ridgeKnots=FloatArray(SkylineRidgeProfile.STEPS)
    private val plants=Path()
    private val clouds=Path()
    private val moonVeil=MoonVeilPainter()
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private var cw=0
    private var ch=0
    private var cached:BiomeSkyline?=null
    fun draw(canvas:Canvas,w:Int,h:Int,biome:BiomeSkyline,cameraX:Double=0.0,daylight:Float=1f,ticks:Long=0L,allowAtmosphericVeil:Boolean=false) {
        if(w<=0 || h<=0) return
        if(cached!=biome || cw!=w || ch!=h) {
            cw=w; ch=h; cached=biome
            val steps=SkylineRidgeProfile.STEPS
            for(layer in ridges.indices) {
                for(i in 0 until steps) ridgeKnots[i]=SkylineRidgeProfile.height(biome,layer,i)
                val path=ridges[layer]; path.rewind(); path.moveTo(-w.toFloat(),h.toFloat())
                // A continuous path eliminates antialiased closure edges at wrapped joins.
                for(i in -steps..2*steps)
                    path.lineTo(i.toFloat()*w/steps,h*ridgeKnots[Math.floorMod(i,steps)])
                path.lineTo(2f*w,h.toFloat()); path.close()
            }
            plants.rewind()
            for(i in 0..23) {
                val x=(i+.3f)*w/24f
                val ground=h*(.61f+sin(i*.79).toFloat()*.025f)
                val treeHeight=h*(.04f+(i*17%11)/220f)
                val trunk=w*.0017f
                plants.addRect(x-trunk,ground-treeHeight,x+trunk,ground,Path.Direction.CW)
                if(biome==BiomeSkyline.LANTERNFEN) {
                    plants.moveTo(x,ground-treeHeight*1.4f)
                    plants.lineTo(x-treeHeight*.25f,ground-treeHeight*.30f)
                    plants.lineTo(x+treeHeight*.25f,ground-treeHeight*.30f); plants.close()
                    plants.addOval(x-treeHeight*.30f,ground-treeHeight*.97f,x+treeHeight*.30f,ground-treeHeight*.45f,Path.Direction.CW)
                } else {
                    plants.moveTo(x-treeHeight*.38f,ground-treeHeight*.8f)
                    plants.lineTo(x-treeHeight*.12f,ground-treeHeight*1.25f)
                    plants.lineTo(x+treeHeight*.42f,ground-treeHeight*.65f)
                    plants.lineTo(x+treeHeight*.15f,ground-treeHeight*.2f); plants.close()
                }
            }
            clouds.rewind()
            for(i in 0..5) {
                val x=w*(i/6f); val y=h*(.11f+(i*13%7)*.018f)
                clouds.addOval(x,y,x+w*.19f,y+h*.025f,Path.Direction.CW)
                clouds.addOval(x+w*.06f,y-h*.009f,x+w*.15f,y+h*.028f,Path.Direction.CW)
            }
        }
        val frame=canvas.save()
        canvas.clipRect(0f,0f,w.toFloat(),h.toFloat())
        if(allowAtmosphericVeil) moonVeil.draw(canvas,w,h,biome,daylight)
        p.color=if(biome==BiomeSkyline.LANTERNFEN) 0x285e647f else 0x286a8a94
        p.alpha=(16+daylight.coerceIn(0f,1f)*24).toInt()
        val drift=((ticks%18000L)/50f)%w
        for(copy in -1..1) {
            val s=canvas.save(); canvas.translate(copy*w+drift,0f); canvas.drawPath(clouds,p); canvas.restoreToCount(s)
        }
        val fen=biome==BiomeSkyline.LANTERNFEN
        for(layer in ridges.indices) {
            p.color=when(layer) { 0->if(fen) 0xff4b435d.toInt() else 0xff3c5865.toInt()
                1->if(fen) 0xff38334c.toInt() else 0xff29424e.toInt()
                else->if(fen) 0xff26233b.toInt() else 0xff20323e.toInt() }
            p.alpha=190+layer*20
            val offset=(-(cameraX*(2+layer*2))%w).toFloat()
            val s=canvas.save(); canvas.translate(offset,0f); canvas.drawPath(ridges[layer],p); canvas.restoreToCount(s)
        }
        p.color=if(fen) 0xff182633.toInt() else 0xff213442.toInt()
        val offset=(-(cameraX*8)%w).toFloat()
        for(copy in -1..1) {
            val s=canvas.save(); canvas.translate(copy*w+offset,0f); canvas.drawPath(plants,p); canvas.restoreToCount(s)
        }
        canvas.restoreToCount(frame)
    }
}
