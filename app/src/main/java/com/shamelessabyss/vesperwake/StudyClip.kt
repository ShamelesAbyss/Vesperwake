// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.InflaterInputStream

/** FBS1. One unmodified sprite track from the actual Foundry atlas,
 * packed by tools/pack_field_studies.py. Decoder never builds a full sheet. */
internal class StudyClip private constructor(val frames:Array<Frame>) {
    class Frame(val width:Int,val height:Int,val ox:Int,val oy:Int,val until:Int,val pixels:IntArray)
    val left=frames.minOf { -it.ox }
    val top=frames.minOf { -it.oy }
    val width=frames.maxOf { it.width-it.ox }-left
    val height=frames.maxOf { it.height-it.oy }-top
    // The shipped cells carry two or three soft alpha rows around a
    // silhouette. Place the entire loop on one common opaque foot line.
    val contact=frames.maxOf { f ->
        f.pixels.indexOfLast { it ushr 24 >= 64 }.coerceAtLeast(0)/f.width+1-f.oy
    }-top
    val period=frames.last().until
    fun index(elapsed:Long):Int {
        val ms=elapsed.coerceAtLeast(0)%period
        return frames.indexOfFirst { ms<it.until }
    }

    companion object {
        const val ASSET="field_studies.bin"
        fun read(kind:Int,open:()->InputStream):StudyClip? {
            val name=localSpecies(kind)?.lowercase()?.replace(' ','-') ?: return null
            return try {
                val bytes=DataInputStream(open()).use { src ->
                    if(src.readInt()!=0x46425331)return null
                    val starts=IntArray(41){ src.readInt() }
                    if(starts[0]!=0 || starts.last() !in 1..240000 ||
                        (0..39).any { starts[it+1]<=starts[it] })return null
                    val offset=starts[kind-4]
                    val length=starts[kind-3]-offset
                    if(length !in 1..32768 || src.skipBytes(offset)!=offset)return null
                    ByteArray(length).also { src.readFully(it) }
                }
                DataInputStream(InflaterInputStream(ByteArrayInputStream(bytes)).buffered()).use { data ->
                    if(data.readUnsignedByte()!=kind)return null
                    val count=data.readUnsignedByte()
                    if(count !in 2..12 || data.readUnsignedShort()!=name.length)return null
                    val label=ByteArray(name.length).also { data.readFully(it) }
                    if(label.toString(Charsets.US_ASCII)!=name)return null
                    var previous=0
                    var total=0
                    val frames=Array(count) {
                        val w=data.readUnsignedByte()
                        val h=data.readUnsignedByte()
                        val dx=data.readByte().toInt()
                        val dy=data.readByte().toInt()
                        val end=data.readUnsignedShort()
                        total+=w*h
                        if(w !in 1..48 || h !in 1..48 || total>8192 || dx !in -48..48 ||
                            dy !in -48..48 || end !in previous+1..4000)return null
                        previous=end
                        val pixels=IntArray(w*h) { Integer.rotateRight(data.readInt(),8) }
                        Frame(w,h,dx,dy,end,pixels)
                    }
                    if(data.read()!=-1)null else StudyClip(frames)
                }
            } catch(_:IOException) { null }
        }
    }
}
