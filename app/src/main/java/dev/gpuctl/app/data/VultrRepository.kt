package dev.gpuctl.app.data

import dev.gpuctl.app.vultr.DryRunLog
import dev.gpuctl.app.vultr.Region
import dev.gpuctl.app.vultr.Snapshot
import dev.gpuctl.app.vultr.VultrClient

/** Single entry point the UI uses for Vultr; wraps [VultrClient] and the stored settings. */
class VultrRepository(
    private val client: VultrClient,
    val settingsStore: SettingsStore,
    val keyStore: ApiKeyStore,
    val dryRunLog: DryRunLog,
) {
    suspend fun regions(): List<Region> = client.listRegions().sortedBy { it.id }

    /** All snapshots on the account, newest first. */
    suspend fun snapshots(): List<Snapshot> =
        client.listSnapshots().sortedByDescending { parseVultrDate(it.dateCreated) }
}
