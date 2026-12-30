package com.rcplayer.app.player

import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

class RcMediaSessionService : MediaSessionService() {
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = null
}
