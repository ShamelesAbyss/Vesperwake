// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/** Bounded strict TextureView evidence; not a scanout timestamp or proof of a new identical frame. */
object EidolithStrictPixelProof {
    const val WIDTH=192
    const val HEIGHT=128
    const val LABEL="VULKAN_RGBA8_SRGB_IDENTITY_RGB1"
    enum class Verdict { NEW, PRIOR_ONLY, MISMATCH, AMBIGUOUS }

    fun geometry(trace:LongArray,generation:Long,serial:Long):Boolean =
        trace.size==27 && trace[0]==1L && generation>0L && serial>0L &&
        trace[1]==generation && trace[2]==serial && trace[3]==24L &&
        trace[4]==WIDTH.toLong() && trace[5]==HEIGHT.toLong() &&
        trace[6]==WIDTH.toLong() && trace[7]==HEIGHT.toLong() &&
        trace[8]==WIDTH.toLong() && trace[9]==HEIGHT.toLong()

    /** Exact existing trace v1 schema. VkFormat=37 (RGBA8 UNORM), VkColorSpace=0 (sRGB nonlinear). */
    fun normalizedVulkan(trace:LongArray?,generation:Long,serial:Long):Boolean =
        trace!=null && geometry(trace,generation,serial) &&
        trace[14]==37L && trace[15]==37L && trace[16]==0L && trace[17]==1L &&
        trace[20]==1L && (21..25).all { trace[it]==0L }

    // Used only on accepted samples, where the arrays have verified equal extents.
    fun maxRgbDelta(expected:IntArray,sample:IntArray):Int {
        require(expected.size==WIDTH*HEIGHT&&sample.size==expected.size)
        var high=0
        for(i in sample.indices) {
            val a=sample[i];val b=expected[i]
            for(shift in 0..2)high=maxOf(high,kotlin.math.abs((a ushr (8*shift) and 255)-(b ushr (8*shift) and 255)))
        }
        return high
    }
    private fun inBand(expected:IntArray,sample:IntArray,rgb:Int):Boolean =
        expected.size==WIDTH*HEIGHT && sample.size==expected.size && sample.indices.all { i ->
            val a=sample[i];val b=expected[i]
            a ushr 24==255 && b ushr 24==255 && (0..2).all { shift ->
                kotlin.math.abs((a ushr (8*shift) and 255)-(b ushr (8*shift) and 255))<=rgb
            }
        }
    fun compare(expected:IntArray,sample:IntArray,limit:Int,priorExpected:IntArray?,priorActual:IntArray?,
                priorLimit:Int):Verdict {
        if(limit !in 0..2||priorLimit !in 0..2||(priorExpected==null)!=(priorActual==null) ||
            !inBand(expected,sample,limit) || sample.none { it and 0xffffff!=0 })return Verdict.MISMATCH
        if(priorExpected==null)return Verdict.NEW
        if(priorActual==null||priorExpected.size!=expected.size||priorActual.size!=sample.size)return Verdict.MISMATCH
        if(priorActual.contentEquals(sample))return Verdict.PRIOR_ONLY
        // Even small noise inside both current and previous bands cannot authorize a fresh ticket.
        if(inBand(priorExpected,sample,maxOf(limit,priorLimit)))return Verdict.AMBIGUOUS
        return Verdict.NEW
    }
}
