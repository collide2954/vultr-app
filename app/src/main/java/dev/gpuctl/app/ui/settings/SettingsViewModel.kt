package dev.gpuctl.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.gpuctl.app.data.AppSettings
import dev.gpuctl.app.data.SettingsValidation
import dev.gpuctl.app.data.VultrRepository
import dev.gpuctl.app.vultr.DryRunEntry
import dev.gpuctl.app.vultr.Region
import dev.gpuctl.app.vultr.Snapshot
import dev.gpuctl.app.vultr.VultrException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.security.GeneralSecurityException
import java.security.ProviderException

data class SettingsUiState(
    val draft: AppSettings,
    val errors: Map<String, String> = emptyMap(),
    val hasKey: Boolean = false,
    val regions: List<Region> = emptyList(),
    val regionsLoading: Boolean = false,
    val snapshots: List<Snapshot> = emptyList(),
    val snapshotsLoading: Boolean = false,
    val dirty: Boolean = false,
    val message: String? = null,
)

class SettingsViewModel(private val repo: VultrRepository) : ViewModel() {

    private val _state = MutableStateFlow(
        SettingsUiState(draft = repo.settingsStore.current, hasKey = repo.keyStore.hasKey()),
    )
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    val dryRunLog: StateFlow<List<DryRunEntry>> = repo.dryRunLog.entries

    fun edit(transform: (AppSettings) -> AppSettings) =
        _state.update { it.copy(draft = transform(it.draft), dirty = true) }

    /** Encrypts and stores [input]. The stored key is never read back into the UI. */
    fun saveKey(input: String) {
        val key = input.trim()
        if (key.isEmpty()) return
        val message = try {
            repo.keyStore.save(key)
            _state.update { it.copy(hasKey = true) }
            "API key saved (encrypted)"
        } catch (e: GeneralSecurityException) {
            "Could not store the key securely on this device"
        } catch (e: ProviderException) {
            "Could not store the key securely on this device"
        }
        _state.update { it.copy(message = message) }
    }

    fun clearKey() {
        repo.keyStore.clear()
        _state.update { it.copy(hasKey = false, message = "API key removed") }
    }

    fun save() {
        val normalized = SettingsValidation.normalize(_state.value.draft)
        val errors = SettingsValidation.validate(normalized)
        if (errors.isNotEmpty()) {
            _state.update { it.copy(draft = normalized, errors = errors, message = "Fix the highlighted fields") }
            return
        }
        // Keep the dry-run switch as currently stored; it is saved on its own when toggled.
        repo.settingsStore.save(normalized.copy(dryRun = repo.settingsStore.current.dryRun))
        _state.update { it.copy(draft = normalized, errors = emptyMap(), dirty = false, message = "Settings saved") }
    }

    fun setDryRun(enabled: Boolean) {
        repo.settingsStore.setDryRun(enabled)
        _state.update { it.copy(draft = it.draft.copy(dryRun = enabled)) }
    }

    fun clearDryRunLog() = repo.dryRunLog.clear()

    fun loadRegions() = load(
        start = { it.copy(regionsLoading = true) },
        fetch = { repo.regions() },
        done = { s, r -> s.copy(regions = r, regionsLoading = false) },
        failed = { it.copy(regionsLoading = false) },
    )

    fun loadSnapshots() = load(
        start = { it.copy(snapshotsLoading = true) },
        fetch = { repo.snapshots() },
        done = { s, r -> s.copy(snapshots = r, snapshotsLoading = false) },
        failed = { it.copy(snapshotsLoading = false) },
    )

    fun messageShown() = _state.update { it.copy(message = null) }

    private fun <T> load(
        start: (SettingsUiState) -> SettingsUiState,
        fetch: suspend () -> T,
        done: (SettingsUiState, T) -> SettingsUiState,
        failed: (SettingsUiState) -> SettingsUiState,
    ) {
        _state.update(start)
        viewModelScope.launch {
            try {
                val result = fetch()
                _state.update { done(it, result) }
            } catch (e: VultrException) {
                _state.update { failed(it).copy(message = e.message) }
            }
        }
    }

    class Factory(private val repo: VultrRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(repo) as T
    }
}
