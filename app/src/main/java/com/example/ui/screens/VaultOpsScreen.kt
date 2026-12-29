package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.local.VaultSettings
import com.example.domain.SysExecutionLog
import com.example.domain.SysTaskType
import com.example.ui.theme.AmberUas
import com.example.ui.theme.CyanTelemetry
import com.example.ui.theme.EmeraldNominal

@Composable
fun VaultOpsScreen(
    vault: VaultSettings,
    vaultTestMessage: String?,
    dryRunEnabled: Boolean,
    orchestratorLogs: List<SysExecutionLog>,
    onSaveVault: (String, String, String, Boolean) -> Unit,
    onClearVault: () -> Unit,
    onTestVault: () -> Unit,
    onToggleDryRun: () -> Unit,
    onRunTask: (SysTaskType) -> Unit,
    modifier: Modifier = Modifier,
) {
    var apiKeyInput by rememberSaveable { mutableStateOf("") }
    var endpointInput by rememberSaveable(vault.endpointUrl) { mutableStateOf(vault.endpointUrl) }
    var modelInput by rememberSaveable(vault.model) { mutableStateOf(vault.model) }
    var fallbackEnabled by rememberSaveable(vault.offlineFallbackEnabled) { mutableStateOf(vault.offlineFallbackEnabled) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Key, contentDescription = null, tint = CyanTelemetry)
                            Text("AI Vault • Clave Única", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            if (vault.isKeyConfigured) vault.maskedKey else "OFFLINE",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (vault.isKeyConfigured) EmeraldNominal else AmberUas,
                        )
                    }

                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        label = { Text("Registrar API Key (única para RAG y Visión)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vault_key_input"),
                    )

                    OutlinedTextField(
                        value = endpointInput,
                        onValueChange = { endpointInput = it },
                        label = { Text("Endpoint Compatible / Proxy Local") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vault_endpoint_input"),
                    )

                    OutlinedTextField(
                        value = modelInput,
                        onValueChange = { modelInput = it },
                        label = { Text("Modelo") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vault_model_input"),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Fallback offline automático", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = fallbackEnabled,
                            onCheckedChange = { fallbackEnabled = it },
                            modifier = Modifier.testTag("vault_fallback_switch"),
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                onSaveVault(
                                    apiKeyInput.ifBlank { vault.apiKey },
                                    endpointInput,
                                    modelInput,
                                    fallbackEnabled,
                                )
                                apiKeyInput = ""
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("vault_save_button"),
                        ) {
                            Text("Guardar")
                        }
                        OutlinedButton(
                            onClick = onTestVault,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("vault_test_button"),
                        ) {
                            Text("Probar")
                        }
                        OutlinedButton(
                            onClick = onClearVault,
                            modifier = Modifier.testTag("vault_clear_button"),
                        ) {
                            Text("Limpiar")
                        }
                    }

                    if (vaultTestMessage != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                vaultTestMessage,
                                style = MaterialTheme.typography.labelSmall,
                                color = CyanTelemetry,
                                modifier = Modifier.padding(8.dp),
                            )
                        }
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Terminal, contentDescription = null, tint = EmeraldNominal)
                            Text("Sys Orchestrator (Allowlist)", style = MaterialTheme.typography.titleMedium)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Dry-Run", style = MaterialTheme.typography.labelSmall)
                            Spacer(Modifier.width(6.dp))
                            Switch(
                                checked = dryRunEnabled,
                                onCheckedChange = { onToggleDryRun() },
                                modifier = Modifier.testTag("orch_dry_run_switch"),
                            )
                        }
                    }

                    SysTaskType.entries.forEach { task ->
                        OutlinedButton(
                            onClick = { onRunTask(task) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("orch_task_${task.name}"),
                        ) {
                            Text(task.label)
                        }
                    }
                }
            }
        }

        items(orchestratorLogs, key = { it.id }) { log ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "${log.taskLabel} • ${if (log.dryRun) "DRY-RUN" else "EXEC"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (log.dryRun) AmberUas else EmeraldNominal,
                    )
                    Text(log.output, style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}
