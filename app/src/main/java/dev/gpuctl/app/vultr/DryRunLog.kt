package dev.gpuctl.app.vultr

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.Instant

/** One request that dry-run mode recorded instead of sending. Never holds the API key. */
data class DryRunEntry(
    val time: Instant,
    val method: String,
    val url: String,
    val body: String?,
)

/**
 * In-memory log of requests that dry-run mode did not send. Keeps the newest [capacity]
 * entries. [onRecord] lets the app mirror entries to Logcat.
 */
class DryRunLog(
    private val capacity: Int = 100,
    private val onRecord: (DryRunEntry) -> Unit = {},
) {
    private val _entries = MutableStateFlow<List<DryRunEntry>>(emptyList())
    val entries: StateFlow<List<DryRunEntry>> = _entries.asStateFlow()

    fun record(entry: DryRunEntry) {
        _entries.update { (it + entry).takeLast(capacity) }
        onRecord(entry)
    }

    fun clear() {
        _entries.value = emptyList()
    }
}
