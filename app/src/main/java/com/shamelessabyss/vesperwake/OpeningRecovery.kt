// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.res.AssetManager
import android.graphics.ImageFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** On some devices the AVC decoder prepares but cannot attach to a consumer
 * Surface. Retry the same offline master without a Surface. Keep decoding and
 * conversion on one bounded worker. A busy display never queues extra frames. */
internal class OpeningRecovery(
    private val assets: AssetManager,
    private val positionMs: Int,
    private val limits: OpeningLimits,
    private val frame: (IntArray, Int) -> Unit,
    private val finished: (durationMs: Int?) -> Unit
) : Runnable {
    private val ui = Handler(Looper.getMainLooper())
    private val pending = AtomicBoolean()
    @Volatile private var cancelled = false

    fun start() {
        try { worker.execute(this) }
        catch (_: RejectedExecutionException) { finished(null) }
    }

    fun close() {
        cancelled = true
        worker.remove(this)
        ui.removeCallbacksAndMessages(null)
    }

    override fun run() {
        if (cancelled) return
        val duration = try {
            val extractor = MediaExtractor()
            try { play(extractor) } finally { extractor.release() }
        } catch (failure: Exception) {
            if (!cancelled) Log.w(TAG, "buffer decoder failed: ${failure.javaClass.simpleName}")
            null
        }
        if (!cancelled) ui.post { if (!cancelled) finished(duration) }
    }

    private fun play(extractor: MediaExtractor): Int? {
        assets.openFd(MASTER_ASSET).use {
            extractor.setDataSource(it.fileDescriptor, it.startOffset, it.length)
        }
        val track = (0 until extractor.trackCount).first {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_VIDEO_AVC
        }
        val format = extractor.getTrackFormat(track)
        val durationUs = format.getLong(MediaFormat.KEY_DURATION)
        require(durationUs in 30_000_000L..30_300_000L)
        require(format.getInteger(MediaFormat.KEY_WIDTH) == 1920 && format.getInteger(MediaFormat.KEY_HEIGHT) == 1080)
        val startUs = (positionMs * 1000L).coerceIn(0, durationUs - 40_000)
        extractor.selectTrack(track)
        if (startUs > 0) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        val decoder = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull {
            !it.isEncoder && (if (Build.VERSION.SDK_INT >= 29) it.isSoftwareOnly else it.name.startsWith("OMX.google.")) &&
                it.supportedTypes.any { type -> type == MediaFormat.MIMETYPE_VIDEO_AVC }
        }
        val codec = if (decoder != null) MediaCodec.createByCodecName(decoder.name)
            else MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            Log.i(TAG, "buffer decoder=${codec.name} start_ms=${startUs/1000}")
            Log.i(TAG, "prepared resume_ms=${startUs/1000}")
            if (!pump(extractor, codec, startUs, durationUs)) return null
        } finally { codec.release() }
        return (durationUs / 1000L).toInt()
    }

    private fun pump(extractor: MediaExtractor, codec: MediaCodec, startUs: Long, durationUs: Long): Boolean {
        val pixels = OpeningPixels()
        val clock = OpeningClock(startUs)
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var samples = 0
        var lastOutput = SystemClock.uptimeMillis()
        var lastPosted = 0L
        var hd = true
        while (!cancelled) {
            if (!inputDone) {
                val input = codec.dequeueInputBuffer(2_000)
                if (input >= 0) {
                    val size = extractor.readSampleData(checkNotNull(codec.getInputBuffer(input)), 0)
                    if (size < 0) {
                        codec.queueInputBuffer(input, 0, 0, durationUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(input, 0, size, extractor.sampleTime, 0)
                        samples++
                        extractor.advance()
                    }
                }
            }
            val out = codec.dequeueOutputBuffer(info, 4_000)
            if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val output = codec.outputFormat
                if (output.containsKey(MediaFormat.KEY_COLOR_STANDARD))
                    hd = output.getInteger(MediaFormat.KEY_COLOR_STANDARD) == MediaFormat.COLOR_STANDARD_BT709
            }
            if (out < 0) {
                if (limits.stalled(lastPosted != 0L, SystemClock.uptimeMillis() - lastOutput)) {
                    if (!cancelled) Log.w(TAG,"buffer stalled samples=$samples eos=$inputDone output=${lastPosted != 0L}")
                    return false
                }
                continue
            }
            lastOutput = SystemClock.uptimeMillis()
            val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
            try {
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    val time = info.presentationTimeUs
                    val delay = clock.delay(time, lastOutput)
                    if (delay != null && (delay > -100L || lastOutput - lastPosted >= 160L)) {
                        waitForFrame(delay)
                        if (!cancelled && pending.compareAndSet(false,true)) {
                            checkNotNull(codec.getOutputImage(out)).use { image ->
                                val crop = image.cropRect
                                // Some AVC outputs expose the last padded macroblock row.
                                require(image.format == ImageFormat.YUV_420_888 &&
                                    crop.width() >= 1920 && crop.height() >= 1080)
                                val planes = image.planes
                                fun plane(i:Int) = planes[i].let {
                                    OpeningPixels.Plane(it.buffer.duplicate(), it.rowStride, it.pixelStride)
                                }
                                pixels.convert(plane(0),plane(1),plane(2),crop.left,crop.top,hd)
                            }
                            lastPosted = SystemClock.uptimeMillis()
                            ui.post {
                                if (!cancelled) frame(pixels.argb, (time/1000).toInt())
                                pending.set(false)
                            }
                        }
                    }
                }
            } finally { codec.releaseOutputBuffer(out, false) }
            if (end) {
                check(lastPosted != 0L)
                clock.delay(durationUs,SystemClock.uptimeMillis())?.let(::waitForFrame)
                return !cancelled
            }
        }
        return false
    }

    private fun waitForFrame(ms: Long) {
        val until = SystemClock.uptimeMillis() + ms.coerceIn(0,250)
        while (!cancelled) {
            val left = until - SystemClock.uptimeMillis()
            if (left <= 0) break
            Thread.sleep(minOf(left, 16L))
        }
    }

    companion object {
        const val MASTER_ASSET = "vesperwake-opening-cinematic.mp4"
        private const val TAG = "VesperAwakening"
        private val worker = ThreadPoolExecutor(1,1,5,TimeUnit.SECONDS,ArrayBlockingQueue(1),
            java.util.concurrent.ThreadFactory { job -> Thread(job,"Vesper-opening") })
            .apply { allowCoreThreadTimeOut(true) }
    }
}
