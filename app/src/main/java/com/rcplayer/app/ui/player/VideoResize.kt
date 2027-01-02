package com.rcplayer.app.ui.player

import com.rcplayer.app.core.model.ResizeMode
import kotlin.math.abs
import kotlin.math.roundToInt

/** The shape of the decoded video and, for the 100% mode, its size in source pixels. */
internal data class VideoShape(val aspect: Float, val width: Int, val height: Int)

internal data class PixelSize(val width: Int, val height: Int)

/**
 * How big the video surface is drawn inside a [container], centred. It may be larger than the
 * container, in which case the edges are off screen.
 */
internal fun resizedVideoSize(mode: ResizeMode, container: PixelSize, video: VideoShape): PixelSize {
    val forced = mode.ratio
    return when {
        forced != null -> fitAspect(forced, container)
        mode == ResizeMode.STRETCH -> container
        mode == ResizeMode.CROP -> coverAspect(video.aspect, container)
        mode == ResizeMode.ORIGINAL -> PixelSize(video.width, video.height)
        else -> fitAspect(video.aspect, container)
    }
}

/**
 * The surface's buffer size when [surface] has a different shape from the video, or null to follow
 * the layout. The effects pipeline keeps a frame's shape inside whatever buffer it is given, so a
 * picture can only be stretched by giving it a buffer of the video's shape and letting the screen
 * scale that to the surface.
 */
internal fun stretchedBufferSize(surface: PixelSize, video: VideoShape): PixelSize? {
    if (surface.height <= 0) return null
    val surfaceAspect = surface.width.toFloat() / surface.height
    return if (abs(surfaceAspect / video.aspect - 1f) <= SHAPE_TOLERANCE) null else fitAspect(video.aspect, surface)
}

private fun fitAspect(aspect: Float, box: PixelSize): PixelSize =
    if (box.width >= box.height * aspect) {
        PixelSize((box.height * aspect).roundToInt(), box.height)
    } else {
        PixelSize(box.width, (box.width / aspect).roundToInt())
    }

private fun coverAspect(aspect: Float, box: PixelSize): PixelSize =
    if (box.width >= box.height * aspect) {
        PixelSize(box.width, (box.width / aspect).roundToInt())
    } else {
        PixelSize((box.height * aspect).roundToInt(), box.height)
    }

// Rounding to whole pixels moves the shape by well under this; a real change of shape does not.
private const val SHAPE_TOLERANCE = 0.005f
