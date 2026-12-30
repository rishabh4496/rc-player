package com.rcplayer.app

import android.app.Application
import com.rcplayer.app.di.AppContainer
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.Security

class RcPlayerApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        installBouncyCastleProvider()
        container = AppContainer(this)
    }

    private fun installBouncyCastleProvider() {
        runCatching {
            Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
            Security.insertProviderAt(BouncyCastleProvider(), 1)
        }
    }
}
