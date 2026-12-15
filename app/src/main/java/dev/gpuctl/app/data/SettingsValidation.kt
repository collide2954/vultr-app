package dev.gpuctl.app.data

/** Field-level validation for [AppSettings]. Returns field name -> message; empty when valid. */
object SettingsValidation {
    private val REGION = Regex("^[a-z0-9-]+$")
    private val PLAN = Regex("^[a-z0-9-]+$")
    private val UUID = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    // RFC 1123 hostname: dot-separated labels of letters, digits and inner hyphens.
    private val HOST_LABEL = Regex("^[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?$")

    const val REGION_FIELD = "region"
    const val PLAN_FIELD = "plan"
    const val LABEL_FIELD = "label"
    const val HOSTNAME_FIELD = "hostname"
    const val FIREWALL_FIELD = "firewallGroupId"
    const val SSHKEY_FIELD = "sshKeyId"
    const val SNAPSHOT_FIELD = "snapshotId"

    fun validate(s: AppSettings): Map<String, String> = buildMap {
        if (s.region.isBlank()) put(REGION_FIELD, "Required")
        else if (!REGION.matches(s.region)) put(REGION_FIELD, "Use the region ID, e.g. ewr")

        if (s.plan.isBlank()) put(PLAN_FIELD, "Required")
        else if (!PLAN.matches(s.plan)) put(PLAN_FIELD, "Use the plan ID, e.g. ${AppSettings.DEFAULT_PLAN}")

        if (s.label.isBlank()) put(LABEL_FIELD, "Required: used to find and protect the server")

        if (s.hostname.isNotBlank() && !isHostname(s.hostname)) put(HOSTNAME_FIELD, "Not a valid hostname")

        if (s.firewallGroupId.isNotBlank() && !UUID.matches(s.firewallGroupId)) put(FIREWALL_FIELD, "Should be a UUID")
        if (s.sshKeyId.isNotBlank() && !UUID.matches(s.sshKeyId)) put(SSHKEY_FIELD, "Should be a UUID")
        if (s.snapshotId.isNotBlank() && !UUID.matches(s.snapshotId)) put(SNAPSHOT_FIELD, "Should be a UUID")
    }

    private fun isHostname(h: String): Boolean =
        h.length <= 253 && h.split('.').all { HOST_LABEL.matches(it) }

    /** Trims whitespace from every text field. */
    fun normalize(s: AppSettings) = s.copy(
        region = s.region.trim(),
        plan = s.plan.trim(),
        label = s.label.trim(),
        hostname = s.hostname.trim(),
        firewallGroupId = s.firewallGroupId.trim(),
        sshKeyId = s.sshKeyId.trim(),
        snapshotId = s.snapshotId.trim(),
    )
}
