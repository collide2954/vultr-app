package dev.gpuctl.app

import android.app.Application
import android.content.Context
import android.util.Log
import dev.gpuctl.app.data.KeystoreApiKeyStore
import dev.gpuctl.app.data.SettingsStore
import dev.gpuctl.app.data.VultrRepository
import dev.gpuctl.app.vultr.DryRunLog
import dev.gpuctl.app.vultr.VultrClient
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class GpuCtlApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/** Manual dependency wiring; one instance per process. */
class AppContainer(context: Context) {
    val keyStore = KeystoreApiKeyStore(context)
    val settingsStore = SettingsStore(context)

    // Dry-run entries contain method, URL and JSON body only — never the API key.
    val dryRunLog = DryRunLog(onRecord = { Log.i(DRY_RUN_TAG, "${it.method} ${it.url} ${it.body.orEmpty()}") })

    private val http = OkHttpClient.Builder()
        .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS)) // TLS only, no cleartext
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    private val client = VultrClient(
        http = http,
        apiKey = keyStore::read,
        isDryRun = { settingsStore.current.dryRun },
        dryRunLog = dryRunLog,
    )

    val repository = VultrRepository(client, settingsStore, keyStore, dryRunLog)

    private companion object {
        const val DRY_RUN_TAG = "GpuCtlDryRun"
    }
}
