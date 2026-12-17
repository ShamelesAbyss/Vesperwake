package com.shamelessabyss.vesperwake.core

import kotlin.math.abs

object PositionalAudioChecks {
    fun run() {
        check(StereoGains.UNITY == StereoGains(1f, 1f))
        check(StereoGains.SILENT == StereoGains(0f, 0f))
        check(PositionalAudio.gains(0.0, 0.0) == StereoGains.UNITY)
        check(PositionalAudio.gains(-0.0, -0.0) == StereoGains.UNITY)
        check(PositionalAudio.CUTOFF_TILES == 12.0 && PositionalAudio.FULL_PAN_TILES == 4.0)
        boundsAndMirrors()
        distanceAndPan()
        invalidOffsets()
        retainedChannels()
        println("POSITIONAL_AUDIO_PASS finite bounded gains, center, mirror, 12-tile cutoff, 4-tile pan, retained per-voice gain weights")
    }

    private fun boundsAndMirrors() {
        for (x in -100..100) for (y in -100..100) {
            val dx = x / 4.0
            val dy = y / 4.0
            val gains = PositionalAudio.gains(dx, dy)
            check(gains.left.isFinite() && gains.left in 0f..1f)
            check(gains.right.isFinite() && gains.right in 0f..1f)
            check(PositionalAudio.gains(dx, dy) == gains) // Deterministic, no state.
            val mirror = PositionalAudio.gains(-dx, dy)
            check(gains.left == mirror.right && gains.right == mirror.left)
            check(gains == PositionalAudio.gains(dx, -dy))
        }
    }

    private fun distanceAndPan() {
        val centeredNear = PositionalAudio.gains(0.0, 1.0)
        val centeredFar = PositionalAudio.gains(0.0, 8.0)
        check(centeredNear.left == centeredNear.right && centeredFar.left == centeredFar.right)
        check(centeredNear.left > centeredFar.left && centeredFar.left > 0f)
        val near = PositionalAudio.gains(1.0, 0.0)
        val far = PositionalAudio.gains(1.0, 8.0)
        check(near.left > far.left && near.right > far.right)
        check(near.right > near.left && near.left > 0f)
        val right = PositionalAudio.gains(4.0, 0.0)
        check(right.left == 0f && abs(right.right - 2f / 3f) < .000001f)
        check(PositionalAudio.gains(-4.0, 0.0) == StereoGains(right.right, 0f))
        check(PositionalAudio.gains(8.0, 0.0).left == 0f)
        val edge = PositionalAudio.gains(0.0, 11.999)
        check(edge.left > 0f && edge.left < .001f)
        for ((dx, dy) in listOf(12.0 to 0.0, -12.0 to 0.0, 0.0 to 12.0,
            0.0 to -12.0, 13.0 to 0.0, 9.0 to 9.0, Double.MAX_VALUE to Double.MAX_VALUE)) {
            check(PositionalAudio.gains(dx, dy) == StereoGains.SILENT)
        }
        for (tiny in listOf(Double.MIN_VALUE, -Double.MIN_VALUE)) {
            val gains = PositionalAudio.gains(tiny, tiny)
            check(gains.left.isFinite() && gains.left in 0f..1f)
            check(gains.right.isFinite() && gains.right in 0f..1f)
        }
    }

    private fun invalidOffsets() {
        for (invalid in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            for (other in listOf(0.0, 1.0, -1.0, invalid)) {
                check(PositionalAudio.gains(invalid, other) == StereoGains.SILENT)
                check(PositionalAudio.gains(other, invalid) == StereoGains.SILENT)
            }
        }
    }

    private fun retainedChannels() {
        // The native Effect retains these weights, and uses these same helpers at play and updates.
        val weights = PositionalAudio.gains(2.0, 0.0)
        val hardRight = PositionalAudio.gains(4.0, 0.0)
        val settings = AudioSettings(true, 80, 70, 60, 85)
        val policy = AudioPolicy().apply { resume(); focusChanged(AudioFocusState.GAIN) }
        for (focus in listOf(AudioFocusState.GAIN, AudioFocusState.DUCK, AudioFocusState.GAIN)) {
            policy.focusChanged(focus)
            for (percent in listOf(100, 50, 0, 25, 100)) {
                val gain = settings.withVolume(AudioChannel.SFX, percent).effective(AudioChannel.SFX) * .55f * policy.routeGain
                val left = weights.leftAt(gain)
                val right = weights.rightAt(gain)
                check(left == weights.left * gain && right == weights.right * gain)
                check(left in 0f..gain && right in 0f..gain) // No boost over legacy.
                check(abs(left * weights.right - right * weights.left) < .000001f)
                if (gain > 0f) check(right > left)
                check(hardRight.leftAt(gain) == 0f && (hardRight.rightAt(gain) > 0f) == (gain > 0f))
                check(StereoGains.UNITY.leftAt(gain) == gain && StereoGains.UNITY.rightAt(gain) == gain)
                check(StereoGains.SILENT.leftAt(gain) == 0f && StereoGains.SILENT.rightAt(gain) == 0f)
            }
        }
        var fader = 0f
        repeat(8) {
            fader = AudioPolicy.ramp(fader, 1f, 40, 250)
            check(weights.leftAt(fader) == weights.left * fader)
            check(weights.rightAt(fader) == weights.right * fader)
        }
        for (invalid in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, -1f)) {
            check(weights.leftAt(invalid) == 0f && weights.rightAt(invalid) == 0f)
        }
        check(weights.leftAt(2f) == weights.left && weights.rightAt(2f) == weights.right)
    }
}

fun main() = PositionalAudioChecks.run()
