package com.rcplayer.app.player.ffmpeg;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.Format;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.CodecParameters;
import androidx.media3.exoplayer.DecoderCounters;
import androidx.media3.exoplayer.DecoderReuseEvaluation;
import androidx.media3.exoplayer.video.VideoRendererEventListener;

/**
 * Media3's decoder renderers report every frame as having square pixels, which squeezes DVD and
 * broadcast video. This puts the stream's pixel shape back into the reported size.
 */
@UnstableApi
final class SquarePixelCorrection implements VideoRendererEventListener {
    private final VideoRendererEventListener delegate;
    private volatile float pixelRatio = 1f;

    SquarePixelCorrection(VideoRendererEventListener delegate) {
        this.delegate = delegate;
    }

    /** The format of the frame about to be shown. */
    void onOutputFormat(Format format) {
        float ratio = format.pixelWidthHeightRatio > 0 ? format.pixelWidthHeightRatio : 1f;
        // The reported width and height are already swapped for a quarter turn.
        boolean quarterTurn = format.rotationDegrees % 180 != 0;
        pixelRatio = quarterTurn ? 1f / ratio : ratio;
    }

    @Override
    public void onVideoSizeChanged(VideoSize size) {
        delegate.onVideoSizeChanged(new VideoSize(size.width, size.height, pixelRatio));
    }

    @Override
    public void onVideoEnabled(@NonNull DecoderCounters counters) {
        delegate.onVideoEnabled(counters);
    }

    @Override
    public void onVideoDecoderInitialized(@NonNull String name, long timestampMs, long durationMs) {
        delegate.onVideoDecoderInitialized(name, timestampMs, durationMs);
    }

    @Override
    public void onVideoInputFormatChanged(@NonNull Format format, @Nullable DecoderReuseEvaluation reuse) {
        delegate.onVideoInputFormatChanged(format, reuse);
    }

    @Override
    public void onDroppedFrames(int count, long elapsedMs) {
        delegate.onDroppedFrames(count, elapsedMs);
    }

    @Override
    public void onVideoFrameProcessingOffset(long totalOffsetUs, int frameCount) {
        delegate.onVideoFrameProcessingOffset(totalOffsetUs, frameCount);
    }

    @Override
    public void onRenderedFirstFrame(@NonNull Object output, long renderTimeMs) {
        delegate.onRenderedFirstFrame(output, renderTimeMs);
    }

    @Override
    public void onVideoDecoderReleased(@NonNull String name) {
        delegate.onVideoDecoderReleased(name);
    }

    @Override
    public void onVideoDisabled(@NonNull DecoderCounters counters) {
        delegate.onVideoDisabled(counters);
    }

    @Override
    public void onVideoCodecError(@NonNull Exception error) {
        delegate.onVideoCodecError(error);
    }

    @Override
    public void onVideoCodecParametersChanged(@NonNull CodecParameters parameters) {
        delegate.onVideoCodecParametersChanged(parameters);
    }
}
