package dev.gpuctl.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Non-secret settings. The API key is stored separately in [ApiKeyStore]. */
data class AppSettings(
    val region: String = "",
    val plan: String = DEFAULT_PLAN,
    val label: String = "",
    val hostname: String = "",
    val firewallGroupId: String = "",
    val sshKeyId: String = "",
    /** Blank means "newest snapshot with status complete". */
    val snapshotId: String = "",
    /** On by default so nothing is changed on Vultr until the user turns it off. */
    val dryRun: Boolean = true,
) {
    companion object {
        const val DEFAULT_PLAN = "vcg-a16-6c-60g-16vram"
    }
}

/** Persists [AppSettings] in private SharedPreferences (excluded from backup). */
class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    val current: AppSettings get() = _settings.value

    fun save(settings: AppSettings) {
        prefs.edit()
            .putString(K_REGION, settings.region)
            .putString(K_PLAN, settings.plan)
            .putString(K_LABEL, settings.label)
            .putString(K_HOSTNAME, settings.hostname)
            .putString(K_FIREWALL, settings.firewallGroupId)
            .putString(K_SSHKEY, settings.sshKeyId)
            .putString(K_SNAPSHOT, settings.snapshotId)
            .putBoolean(K_DRY_RUN, settings.dryRun)
            .apply()
        _settings.value = settings
    }

    fun setDryRun(enabled: Boolean) = save(current.copy(dryRun = enabled))

    private fun load(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            region = prefs.getString(K_REGION, d.region).orEmpty(),
            plan = prefs.getString(K_PLAN, d.plan).orEmpty(),
            label = prefs.getString(K_LABEL, d.label).orEmpty(),
            hostname = prefs.getString(K_HOSTNAME, d.hostname).orEmpty(),
            firewallGroupId = prefs.getString(K_FIREWALL, d.firewallGroupId).orEmpty(),
            sshKeyId = prefs.getString(K_SSHKEY, d.sshKeyId).orEmpty(),
            snapshotId = prefs.getString(K_SNAPSHOT, d.snapshotId).orEmpty(),
            dryRun = prefs.getBoolean(K_DRY_RUN, d.dryRun),
        )
    }

    private companion object {
        const val K_REGION = "region"
        const val K_PLAN = "plan"
        const val K_LABEL = "label"
        const val K_HOSTNAME = "hostname"
        const val K_FIREWALL = "firewall_group_id"
        const val K_SSHKEY = "sshkey_id"
        const val K_SNAPSHOT = "snapshot_id"
        const val K_DRY_RUN = "dry_run"
    }
}
