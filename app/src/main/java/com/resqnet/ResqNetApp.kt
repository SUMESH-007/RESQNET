package com.resqnet

import android.app.Application
import android.util.Log
import androidx.core.content.ContextCompat
import com.resqnet.data.database.DatabaseProtection
import com.resqnet.map.offline.BundledMapInstaller
import com.resqnet.service.MeshService
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class ResqNetApp : Application() {

    @Inject
    lateinit var bundledMaps: BundledMapInstaller

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        instance = this
        // Installed first, so a crash anywhere after this point leaves a readable report on the
        // phone. A physical device is often not attached to a computer when it crashes.
        runCatching { com.resqnet.core.CrashReporter.install(this) }
        // Runs before Hilt builds the database provider: it encrypts a pre-existing plaintext
        // database (SQLCipher) or decides that this process must open it unencrypted. Bounded,
        // one-time work that never touches an open file, so it is safe here.
        runCatching { DatabaseProtection.ensure(this) }
            .onFailure { Log.w(TAG, "Database protection check failed: ${it.javaClass.simpleName}") }
            .onSuccess { if (!it.encrypted) Log.w(TAG, "Database file is not encrypted") }
        // osmdroid needs a user agent and its own cache directory; tiles are cached so a map
        // viewed once still renders when the network is gone.
        runCatching {
            val osmdroid = org.osmdroid.config.Configuration.getInstance()
            osmdroid.userAgentValue = packageName
            osmdroid.load(this, getSharedPreferences("osmdroid", MODE_PRIVATE))
        }.onFailure { Log.w(TAG, "osmdroid configuration failed: ${it.javaClass.simpleName}") }
        // Installs the bundled Coimbatore offline map pack on first launch. Copies and checks the
        // MBTiles file on an IO thread, never on the main thread. Later launches skip the copy.
        appScope.launch {
            runCatching { bundledMaps.installIfNeeded() }
                .onFailure { Log.w(TAG, "Bundled map setup failed: ${it.javaClass.simpleName}") }
        }
    }

    /** Starts the foreground mesh service once a local profile exists. */
    fun startMeshServiceIfReady() {
        runCatching {
            ContextCompat.startForegroundService(
                this,
                MeshService.startIntent(this)
            )
        }.onFailure { Log.w(TAG, "Mesh service could not be started: ${it.javaClass.simpleName}") }
    }

    companion object {
        private const val TAG = "ResqNetApp"

        lateinit var instance: ResqNetApp
            private set
    }
}
