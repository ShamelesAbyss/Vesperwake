// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.PI

/** Frozen alongside EWS1. No raw tile, ore, or alternate targeting data crosses this boundary. */
class ExpeditionVisual(
    private val light:LightField, private val surface:StrataSlice?,
    private val pose:Int, private val leftFacing:Boolean, private val upgraded:Boolean,
    private val selection:Tile, private val ready:Boolean, private val progress:Float,
    private val moss:Int, private val earth:Int, private val stone:Int, private val lumen:Int,
    private val environment:ExpeditionEnvironment?=null,
) {
    companion object {
        const val TUPLE_BYTES=56
        const val WIRE_BYTES=1812
        const val MAGIC=0x31505845
        const val LIVING=0x32505845

        /** Called by the paired-frame validator after its common 112-byte header. */
        fun validLivingBody(b:ByteBuffer):Boolean {
            if(b.position()!=112 || b.limit()!=WIRE_BYTES || b.order()!=ByteOrder.LITTLE_ENDIAN) return false
            repeat(425) { if((b.short.toInt() and 65535) ushr 9 > 8) return false }
            if(b.short.toInt()!=0 || b.int !in 0..4095) return false
            val count=b.int
            if(count !in 0..Wildlife.MAX) return false
            repeat(count) {
                val a=b.int
                if(a ushr 26!=0 || (a and 511)>320 || ((a ushr 9) and 511)>256 ||
                    (a ushr 21 and 3)==3 || (a and (1 shl 18)==0 && a and 0x3900000!=0)) return false
            }
            while(b.hasRemaining()) if(b.int!=0) return false
            return true
        }
    }
    internal fun placementMaterial():Tile?=selection.takeIf { it!=Tile.AIR && it!=Tile.BEDROCK }

    internal fun freeze(packet:ByteArray,q:EidolithLiveSceneSource.Request,ox:Int,oy:Int,
                        left:Int,top:Int,cols:Int,rows:Int):ByteArray? {
        val strata=surface ?: return null
        val pitch=q.pitch
        if(pitch !in 8..24 || strata.first!=left || strata.columns!=cols ||
            light.left!=left || light.top!=top || light.width!=cols || light.height!=rows ||
            pose !in 0 until PrismaAtlas.SURVEYOR_COUNT || !progress.isFinite()) return null
        val dx=Math.floorDiv(-ox,pitch)
        val dy=Math.floorDiv(-oy,pitch)
        if(dx<1 || dy<1 || Math.floorDiv(q.width-1-ox,pitch)>=cols-1 ||
            Math.floorDiv(q.height-1-oy,pitch)>=rows-1) return null
        val wx=left+dx
        val wy=top+dy
        val b=ByteBuffer.allocate(WIRE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        b.put(packet,0,TUPLE_BYTES) // exact generation tuple and extent
        b.putInt(if(environment==null) MAGIC else LIVING).putInt(pitch).putInt(ox+dx*pitch).putInt(oy+dy*pitch)
        b.putInt(wx).putInt(wy).putInt(pose)
        b.putInt((if(leftFacing) 1 else 0) or (if(upgraded) 2 else 0) or (if(ready) 4 else 0))
        b.putInt(selection.ordinal).putInt((progress.coerceIn(0f,1f)*100).toInt())
        b.putInt(moss).putInt(earth).putInt(stone).putInt(lumen)
        for(y in 0..16) for(x in 0..24) {
            if(ox+(dx+x)*pitch>=q.width || oy+(dy+y)*pitch>=q.height) {
                if(environment==null) b.putInt(0) else b.putShort(0)
                continue
            }
            val depth=(wy+y-strata.elevation(dx+x)).coerceIn(-128,127)
            val steppe=RegionClimate.at(wx+x)==Biome.VITRIAL_STEPPE
            val cell=(depth and 255) or (if(steppe) 256 else 0) or
                (light.at(wx+x,wy+y).coerceIn(0,8) shl 9)
            if(environment==null) b.putInt(cell shl 8) else b.putShort(cell.toShort())
        }
        if(environment!=null) {
            b.putShort(0)
            environment.write(b,q,wx,wy,ox+dx*pitch,oy+dy*pitch)
        }
        return b.array()
    }
}

// Used only while freezing one WorldLane publication. No clocks or retained creature state.
class ExpeditionEnvironment(
    private val animals:List<Sighting>, private val motion:MosskipperMotion.Frame,
    private val warning:StrikeWarning?, private val tick:Long, private val playerX:Double,
    private val day:Double, private val weather:Weather, private val animate:Boolean,
    private val stride:SurveyorStride.Pose, private val mining:Boolean,
) {
    internal fun write(b:ByteBuffer,q:EidolithLiveSceneSource.Request,wx:Int,wy:Int,ox:Int,oy:Int) {
        val daylight=((1+sin(2*PI*day))*127.5).roundToInt()
        val rotation=SurveyorGearMotion.rotationDegrees(stride.swing,stride.tuck,
            stride.swing!=0f,mining,animate)
        val gear=rotation.compareTo(0f)+1
        b.putInt(daylight or (if(weather==Weather.RAIN) 256 else 0) or
            (gear shl 9) or (if(animate) 2048 else 0))
        val countAt=b.position()
        b.putInt(0)
        var count=0
        for(i in animals.indices) {
            val a=animals[i]
            val pos=if(animate) motion.visualX(a,tick) else a.x.toDouble()
            val x=ox+((pos+.5-wx)*q.pitch).roundToInt()
            val y=oy+(a.ground-wy)*q.pitch
            if(x < -q.pitch || x>=q.width+q.pitch || y<0 || y>=q.height+2*q.pitch) continue
            val glass=a.species==Species.GLASSBACK
            val left=if(pos!=a.x.toDouble()) pos>a.x else if(glass)
                a.intent==Intent.WARN && a.x+.5>playerX else a.intent==Intent.FLEE && a.x+.5<playerX
            val warn=glass && GlassbackTelegraph.warningVisible(a.intent==Intent.WARN,warning,a.id,tick)
            val tell=glass && GlassbackTelegraph.warningVisible(false,warning,a.id,tick)
            val crest=if(glass) (3*GlassbackTelegraph.extension(warning,a.id,tick,enabled=animate)).roundToInt() else 0
            val step=if(animate) motion.gait(a,tick).compareTo(0.0)+1 else 1
            b.putInt((x+64) or ((y+64) shl 9) or (if(glass) 1 shl 18 else 0) or
                (if(left) 1 shl 19 else 0) or (if(warn) 1 shl 20 else 0) or
                (step shl 21) or (crest shl 23) or (if(tell) 1 shl 25 else 0))
            if(++count==Wildlife.MAX) break
        }
        b.putInt(countAt,count)
    }
}
