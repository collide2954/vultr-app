package dev.gpuctl.app.data

import dev.gpuctl.app.vultr.Snapshot
import dev.gpuctl.app.vultr.SnapshotStatus
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/** Parses Vultr timestamps such as "2020-10-10T01:56:20+00:00". Returns null if unparseable. */
fun parseVultrDate(value: String): Instant? =
    try {
        OffsetDateTime.parse(value).toInstant()
    } catch (e: DateTimeParseException) {
        null
    }

object SnapshotSelection {
    sealed interface Result {
        data class Selected(val snapshot: Snapshot, val automatic: Boolean) : Result
        data class Problem(val message: String) : Result
    }

    /**
     * Picks the snapshot to deploy. With [configuredId] blank, the newest snapshot whose status
     * is complete; otherwise the configured one, which must exist and be complete.
     */
    fun resolve(snapshots: List<Snapshot>, configuredId: String): Result {
        if (configuredId.isBlank()) {
            val newest = snapshots
                .filter { it.status == SnapshotStatus.COMPLETE }
                .mapNotNull { s -> parseVultrDate(s.dateCreated)?.let { s to it } }
                .maxByOrNull { it.second }
                ?.first
                ?: return Result.Problem("No snapshot with status complete")
            return Result.Selected(newest, automatic = true)
        }
        val chosen = snapshots.firstOrNull { it.id == configuredId }
            ?: return Result.Problem("Selected snapshot $configuredId no longer exists")
        if (chosen.status != SnapshotStatus.COMPLETE) {
            return Result.Problem("Selected snapshot is ${chosen.status.ifBlank { "in an unknown state" }}, not complete")
        }
        return Result.Selected(chosen, automatic = false)
    }
}
