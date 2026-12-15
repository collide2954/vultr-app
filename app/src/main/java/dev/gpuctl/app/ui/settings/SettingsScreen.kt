package dev.gpuctl.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.gpuctl.app.data.SettingsValidation as V
import dev.gpuctl.app.data.SnapshotSelection
import dev.gpuctl.app.data.VultrRepository
import dev.gpuctl.app.ui.formatBytes
import dev.gpuctl.app.vultr.DryRunEntry
import dev.gpuctl.app.vultr.Snapshot
import dev.gpuctl.app.vultr.SnapshotStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(repository: VultrRepository) {
    val vm: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory(repository))
    val state by vm.state.collectAsStateWithLifecycle()
    val log by vm.dryRunLog.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            vm.messageShown()
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Settings") }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ApiKeySection(state, vm)
            HorizontalDivider()
            ServerSection(state, vm)
            HorizontalDivider()
            SnapshotSection(state, vm)
            Button(onClick = vm::save, enabled = state.dirty, modifier = Modifier.fillMaxWidth()) {
                Text("Save settings")
            }
            HorizontalDivider()
            DryRunSection(state.draft.dryRun, log, vm)
        }
    }
}

@Composable
private fun SectionTitle(text: String) =
    Text(text, style = MaterialTheme.typography.titleMedium)

@Composable
private fun ApiKeySection(state: SettingsUiState, vm: SettingsViewModel) {
    SectionTitle("Vultr API key")
    Text(
        if (state.hasKey) "Saved, encrypted with the Android Keystore. Enter a new key to replace it."
        else "Not set. Create one in the Vultr console under Account › API.",
        style = MaterialTheme.typography.bodyMedium,
    )
    // Plain remember (not rememberSaveable/rememberTextFieldState) so the typed key is never
    // written to the saved-instance-state bundle. Secure fields also block copy and cut.
    val keyField = remember { TextFieldState() }
    OutlinedSecureTextField(
        state = keyField,
        label = { Text(if (state.hasKey) "New API key" else "API key") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = {
                vm.saveKey(keyField.text.toString())
                keyField.clearText()
            },
            enabled = keyField.text.isNotBlank(),
        ) { Text("Save key") }
        if (state.hasKey) OutlinedButton(onClick = vm::clearKey) { Text("Remove key") }
    }
}

@Composable
private fun ServerSection(state: SettingsUiState, vm: SettingsViewModel) {
    val d = state.draft
    SectionTitle("Server")

    // Region: free text, with a picker filled from GET /regions.
    var regionMenu by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Field("Region ID", d.region, state.errors[V.REGION_FIELD], Modifier.weight(1f)) { v -> vm.edit { it.copy(region = v) } }
        Box {
            TextButton(onClick = {
                if (state.regions.isEmpty()) vm.loadRegions()
                regionMenu = true
            }) {
                if (state.regionsLoading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text("Choose")
            }
            DropdownMenu(expanded = regionMenu && state.regions.isNotEmpty(), onDismissRequest = { regionMenu = false }) {
                state.regions.forEach { r ->
                    DropdownMenuItem(
                        text = { Text("${r.id} — ${r.city}, ${r.country}") },
                        onClick = { vm.edit { it.copy(region = r.id) }; regionMenu = false },
                    )
                }
            }
        }
    }
    Field("Plan ID", d.plan, state.errors[V.PLAN_FIELD]) { v -> vm.edit { it.copy(plan = v) } }
    Field("Instance label", d.label, state.errors[V.LABEL_FIELD]) { v -> vm.edit { it.copy(label = v) } }
    Field("Hostname (optional)", d.hostname, state.errors[V.HOSTNAME_FIELD]) { v -> vm.edit { it.copy(hostname = v) } }
    Field("Firewall group ID (optional)", d.firewallGroupId, state.errors[V.FIREWALL_FIELD]) { v ->
        vm.edit { it.copy(firewallGroupId = v) }
    }
    Field("SSH key ID (optional)", d.sshKeyId, state.errors[V.SSHKEY_FIELD]) { v -> vm.edit { it.copy(sshKeyId = v) } }
}

@Composable
private fun SnapshotSection(state: SettingsUiState, vm: SettingsViewModel) {
    SectionTitle("Snapshot to deploy")
    var menu by remember { mutableStateOf(false) }
    val configured = state.draft.snapshotId
    val summary = when {
        configured.isBlank() && state.snapshots.isEmpty() -> "Newest snapshot with status complete (automatic)"
        state.snapshots.isEmpty() -> "Snapshot $configured"
        else -> when (val r = SnapshotSelection.resolve(state.snapshots, configured)) {
            is SnapshotSelection.Result.Selected ->
                (if (r.automatic) "Automatic: newest complete — " else "") + describe(r.snapshot)
            is SnapshotSelection.Result.Problem -> r.message
        }
    }
    Text(summary, style = MaterialTheme.typography.bodyMedium)
    state.errors[V.SNAPSHOT_FIELD]?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Box {
        OutlinedButton(onClick = {
            vm.loadSnapshots()
            menu = true
        }) {
            if (state.snapshotsLoading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Text("Choose snapshot")
        }
        DropdownMenu(expanded = menu && !state.snapshotsLoading, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text("Newest complete (automatic)") },
                onClick = { vm.edit { it.copy(snapshotId = "") }; menu = false },
            )
            state.snapshots.forEach { s ->
                DropdownMenuItem(
                    text = { Text(describe(s)) },
                    enabled = s.status == SnapshotStatus.COMPLETE,
                    onClick = { vm.edit { it.copy(snapshotId = s.id) }; menu = false },
                )
            }
        }
    }
}

private fun describe(s: Snapshot): String =
    "${s.description.ifBlank { s.id.take(8) }} · ${s.dateCreated.take(16).replace('T', ' ')} · " +
        "${formatBytes(s.size)} · ${s.status}"

@Composable
private fun DryRunSection(dryRun: Boolean, log: List<DryRunEntry>, vm: SettingsViewModel) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            SectionTitle("Dry-run mode")
            Text(
                "When on, requests that would change anything on Vultr are logged here instead of " +
                    "being sent. Read-only requests (status, lists) are still sent.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Spacer(Modifier.size(8.dp))
        Switch(checked = dryRun, onCheckedChange = vm::setDryRun)
    }
    if (log.isNotEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Logged requests (${log.size})", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = vm::clearDryRunLog) { Text("Clear") }
        }
        log.asReversed().forEach { e ->
            Text(
                "${e.time} ${e.method} ${e.url}" + (e.body?.let { "\n$it" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    error: String?,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
        modifier = modifier,
    )
}
