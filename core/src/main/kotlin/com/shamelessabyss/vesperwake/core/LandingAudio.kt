package com.shamelessabyss.vesperwake.core

/** Artistic SFX dynamics, not an impact-force or fall-damage simulation. */
object LandingAudio {
    const val QUIET_GAIN=.25f
    // Presentation calibration in tiles/tick; existing physics remains the authority.
    const val FULL_GAIN_SPEED=.42

    /** Captured before the landing tick; negative/nonfinite observations fail silent. */
    fun gains(incomingVelocity:Double):StereoGains {
        if(!incomingVelocity.isFinite() || incomingVelocity<0.0) return StereoGains.SILENT
        val fraction=(incomingVelocity/FULL_GAIN_SPEED).coerceIn(0.0,1.0)
        val gain=(QUIET_GAIN+(1.0-QUIET_GAIN)*fraction*fraction).toFloat()
        return StereoGains(gain,gain)
    }
}
