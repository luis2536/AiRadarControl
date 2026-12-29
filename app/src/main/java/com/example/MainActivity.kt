package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.AegisViewModel
import com.example.ui.screens.CamoUasScreen
import com.example.ui.screens.CopilotRavScreen
import com.example.ui.screens.RadarAtcScreen
import com.example.ui.screens.VaultOpsScreen
import com.example.ui.theme.AegisAtcTheme
import com.example.ui.theme.CyanTelemetry
import com.example.ui.theme.EmeraldNominal

private enum class AegisTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    RADAR("ATC Radar", Icons.Filled.Radar, Icons.Outlined.Radar),
    CAMO_UAS("CAMO / UAS", Icons.Filled.Build, Icons.Outlined.Build),
    COPILOT("Copiloto RAV", Icons.Filled.MenuBook, Icons.Outlined.MenuBook),
    VAULT("AI Vault", Icons.Filled.Key, Icons.Outlined.Key),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AegisAtcTheme {
                AegisAppShell()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AegisAppShell(vm: AegisViewModel = viewModel()) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val camoEntities by vm.camoEntities.collectAsStateWithLifecycle()
    val camoPredictions by vm.camoPredictions.collectAsStateWithLifecycle()
    val cpdlcLogs by vm.cpdlcLogs.collectAsStateWithLifecycle()
    val vaultSettings by vm.vaultSettings.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(AegisTab.RADAR) }

    BackHandler(enabled = currentTab != AegisTab.RADAR) {
        currentTab = AegisTab.RADAR
    }

    val containerWidthPx = LocalWindowInfo.current.containerSize.width
    val useRail = containerWidthPx > 1400

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = {
                    Column {
                        Text("AegisATC-Core", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Cintrope / sincropilab • FIR Maiquetía",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.padding(end = 12.dp),
                    ) {
                        Text(
                            text = if (vaultSettings.isKeyConfigured) "VAULT LIVE" else "LOCAL-FIRST",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (vaultSettings.isKeyConfigured) EmeraldNominal else CyanTelemetry,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                },
            )
        },
        bottomBar = {
            if (!useRail) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    AegisTab.entries.forEach { tab ->
                        val selected = currentTab == tab
                        NavigationBarItem(
                            selected = selected,
                            onClick = { currentTab = tab },
                            icon = {
                                Icon(
                                    if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = tab.label,
                                )
                            },
                            label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("nav_tab_${tab.name}"),
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (useRail) {
                NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                    AegisTab.entries.forEach { tab ->
                        val selected = currentTab == tab
                        NavigationRailItem(
                            selected = selected,
                            onClick = { currentTab = tab },
                            icon = {
                                Icon(
                                    if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = tab.label,
                                )
                            },
                            label = { Text(tab.label) },
                            modifier = Modifier.testTag("rail_tab_${tab.name}"),
                        )
                    }
                }
            }

            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                val contentModifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)

                when (currentTab) {
                    AegisTab.RADAR -> RadarAtcScreen(
                        state = uiState,
                        cpdlcLogs = cpdlcLogs,
                        onToggleSim = vm::toggleSimulation,
                        onResetSim = vm::resetScenario,
                        onInjectIntrusion = vm::injectUasIntrusion,
                        onSelectTrack = vm::selectTrack,
                        onApplyMetar = vm::applyMetarSample,
                        onSendCpdlc = vm::sendCpdlcClearance,
                        onAckCpdlc = vm::acknowledgeCpdlc,
                        onSilentHandoff = vm::performSilentHandoff,
                        modifier = contentModifier,
                    )
                    AegisTab.CAMO_UAS -> CamoUasScreen(
                        camoEntities = camoEntities,
                        camoPredictions = camoPredictions,
                        uasTelemetry = uiState.uasTelemetry,
                        visionVerdict = uiState.visionVerdict,
                        onLogCamoCycle = vm::logCamoCycle,
                        onValidateUas = vm::validateUasScenario,
                        onInspectVision = vm::inspectVisionBitmap,
                        modifier = contentModifier,
                    )
                    AegisTab.COPILOT -> CopilotRavScreen(
                        history = uiState.copilotHistory,
                        loading = uiState.copilotLoading,
                        onAsk = vm::askRavCopilot,
                        modifier = contentModifier,
                    )
                    AegisTab.VAULT -> VaultOpsScreen(
                        vault = vaultSettings,
                        vaultTestMessage = uiState.vaultTestMessage,
                        dryRunEnabled = uiState.dryRunEnabled,
                        orchestratorLogs = uiState.orchestratorLogs,
                        onSaveVault = vm::saveVaultCredentials,
                        onClearVault = vm::clearVaultKey,
                        onTestVault = vm::testVaultConnection,
                        onToggleDryRun = vm::toggleDryRun,
                        onRunTask = vm::executeSysTask,
                        modifier = contentModifier,
                    )
                }
            }
        }
    }
}
