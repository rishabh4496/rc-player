package com.rcplayer.app.data.network.cast

import android.content.Context
import com.rcplayer.app.core.model.VideoItem
import com.rcplayer.app.data.network.server.RcLocalShareServerImpl
import com.rcplayer.app.data.network.server.RangeStreamOpener
import com.rcplayer.app.data.network.server.StreamOpener
import java.net.InetAddress

/** Dedicated tokenized one-item session backed by the app's existing local share HTTP server. */
class CastMediaServer(
    context: Context? = null,
    port: Int = 0,
    bindAddress: InetAddress? = null,
    private val sizeResolver: (VideoItem) -> Long = { it.sizeBytes },
    private val streamOpener: RangeStreamOpener,
) {
    private val localShare = RcLocalShareServerImpl(
        context = context,
        port = port,
        streamOpener = StreamOpener { null },
        bindAddressOverride = bindAddress,
    )

    fun start(video: VideoItem): String = localShare.startCast(video, sizeResolver, streamOpener)
    fun stop() = localShare.stop()
}
