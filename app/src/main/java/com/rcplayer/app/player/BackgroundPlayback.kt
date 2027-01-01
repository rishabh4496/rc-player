package com.rcplayer.app.player

/**
 * Whether audio can be handed to the low-power audio chip while nothing is on screen. That path
 * bypasses the app's processing, so any speed, delay, boost or equaliser change rules it out.
 */
fun canOffloadAudio(speed: Float, audioDelayMs: Int, audioBoostDb: Int, eqBandLevelsMb: List<Int>): Boolean =
    speed == 1f && audioDelayMs == 0 && audioBoostDb == 0 && eqBandLevelsMb.all { it == 0 }
