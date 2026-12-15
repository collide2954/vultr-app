package dev.gpuctl.app.vultr

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Models for the subset of the Vultr API v2 this app uses.
 * Field names follow the Vultr v2 API reference. Unknown fields are ignored when
 * decoding, so additions on Vultr's side do not break the app.
 */

/** Snapshot status values documented by Vultr: pending, complete, deleted. */
object SnapshotStatus {
    const val PENDING = "pending"
    const val COMPLETE = "complete"
    const val DELETED = "deleted"
}

@Serializable
data class Snapshot(
    val id: String,
    @SerialName("date_created") val dateCreated: String = "",
    val description: String = "",
    /** Snapshot size in bytes. */
    val size: Long = 0,
    @SerialName("compressed_size") val compressedSize: Long? = null,
    val status: String = "",
    @SerialName("os_id") val osId: Int? = null,
    @SerialName("app_id") val appId: Int? = null,
)

@Serializable
data class Instance(
    val id: String,
    val label: String = "",
    val hostname: String = "",
    @SerialName("main_ip") val mainIp: String = "",
    /** Subscription status, e.g. "active", "pending". */
    val status: String = "",
    /** e.g. "running", "stopped". */
    @SerialName("power_status") val powerStatus: String = "",
    /** Detailed status: none, locked, installingbooting, isomounting, ok. */
    @SerialName("server_status") val serverStatus: String = "",
    val region: String = "",
    val plan: String = "",
    @SerialName("date_created") val dateCreated: String = "",
)

@Serializable
data class Region(
    val id: String,
    val city: String = "",
    val country: String = "",
    val continent: String = "",
    val options: List<String> = emptyList(),
)

@Serializable
data class Meta(
    val total: Int = 0,
    val links: Links = Links(),
)

@Serializable
data class Links(
    val next: String = "",
    val prev: String = "",
)

@Serializable
internal data class SnapshotList(val snapshots: List<Snapshot> = emptyList(), val meta: Meta = Meta())

@Serializable
internal data class InstanceList(val instances: List<Instance> = emptyList(), val meta: Meta = Meta())

@Serializable
internal data class RegionList(val regions: List<Region> = emptyList(), val meta: Meta = Meta())

@Serializable
internal data class InstanceEnvelope(val instance: Instance)

@Serializable
internal data class ErrorBody(val error: String = "", val status: Int? = null)
