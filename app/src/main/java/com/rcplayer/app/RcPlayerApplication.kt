package com.rcplayer.app

import android.app.Application
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.Security

class RcPlayerApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        installBouncyCastleProvider()
    }

    private fun installBouncyCastleProvider() {
        runCatching {
            Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
            Security.insertProviderAt(BouncyCastleProvider(), 1)
        }
    }
}
