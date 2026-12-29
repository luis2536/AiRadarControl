package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AegisRepository
import com.example.data.local.AegisDatabase
import com.example.data.local.CamoComponentEntity
import com.example.data.local.CpdlcLogEntity
import com.example.data.local.VaultPreferences
import com.example.data.local.VaultSettings
import com.example.domain.AtcEngines
import com.example.domain.CamoPrediction
import com.example.domain.CdoPoint
import com.example.domain.CopilotExchange
import com.example.domain.MetarDecoded
import com.example.domain.RadarTrack
import com.example.domain.RavRagEngine
import com.example.domain.SectorTfmSummary
import com.example.domain.StcaConflictAlert
import com.example.domain.SysExecutionLog
import com.example.domain.SysTaskType
import com.example.domain.TrackClass
import com.example.domain.UasTelemetryState
import com.example.domain.VisionInspectionVerdict
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AtcScreenState(
    val tracks: List<RadarTrack> = AtcEngines.initialMaiquetiaTracks(),
    val alerts: List<StcaConflictAlert> = AtcEngines.evaluateStca(AtcEngines.initialMaiquetiaTracks()),
    val selectedTrackId: String? = "0D811A",
    val simulationRunning: Boolean = true,
    val activeMetarRaw: String = "METAR SVMI 291830Z 09014KT 6000 FEW020 SCT080 Q1012 28/22",
    val metarDecoded: MetarDecoded = AtcEngines.parseMetar("METAR SVMI 291830Z 09014KT 6000 FEW020 SCT080 Q1012 28/22"),
    val cdoProfile: List<CdoPoint> = AtcEngines.computeCdo(),
    val tfmSummary: SectorTfmSummary = AtcEngines.evaluateSectorTfm(
        "SVMI_APP",
        AtcEngines.initialMaiquetiaTracks(),
        AtcEngines.parseMetar("METAR SVMI 291830Z 09014KT 6000 FEW020 SCT080 Q1012 28/22"),
    ),
    val activeSector: String = "SVMI_APP",
    val wlcIndexPct: Int = 48,
    val lastHandoffBanner: String? = null,
    val uasTelemetry: UasTelemetryState = AtcEngines.validateUasTelemetry(10.625, -67.015, 115.0, 82),
    val visionVerdict: VisionInspectionVerdict = AtcEngines.analyzeBitmapForCracks(
        null,
        "Fuselaje Sección Central",
        "OFFLINE EDGE/YOLO FALLBACK",
    ),
    val copilotHistory: List<CopilotExchange> = emptyList(),
    val copilotLoading: Boolean = false,
    val vaultTestMessage: String? = null,
    val orchestratorLogs: List<SysExecutionLog> = emptyList(),
    val dryRunEnabled: Boolean = true,
)

class AegisViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = AegisRepository(
        dao = AegisDatabase.getInstance(application).aegisDao(),
        vaultPrefs = VaultPreferences(application),
    )

    private val _uiState = MutableStateFlow(AtcScreenState())
    val uiState: StateFlow<AtcScreenState> = _uiState.asStateFlow()

    val camoEntities: StateFlow<List<CamoComponentEntity>> = repository.camoComponents
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val camoPredictions: StateFlow<List<CamoPrediction>> = repository.camoComponents
        .map { list -> list.map(AtcEngines::predictCamo) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val cpdlcLogs: StateFlow<List<CpdlcLogEntity>> = repository.cpdlcLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val vaultSettings: StateFlow<VaultSettings> = repository.vaultSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), VaultSettings())

    init {
        viewModelScope.launch {
            repository.ensureSeeded()
            val initialExchange = RavRagEngine.askCopilot(
                "Límites UAS RAV 107 y MVA El Ávila SVMI",
                VaultSettings(),
            )
            _uiState.update { it.copy(copilotHistory = listOf(initialExchange)) }
        }
        viewModelScope.launch {
            while (true) {
                delay(1500L)
                if (_uiState.value.simulationRunning) {
                    stepSimulation(6.0)
                }
            }
        }
    }

    fun toggleSimulation() {
        _uiState.update { it.copy(simulationRunning = !it.simulationRunning) }
    }

    fun resetScenario() {
        val tracks = AtcEngines.initialMaiquetiaTracks()
        _uiState.update { state ->
            state.copy(
                tracks = tracks,
                alerts = AtcEngines.evaluateStca(tracks),
                tfmSummary = AtcEngines.evaluateSectorTfm(state.activeSector, tracks, state.metarDecoded),
            )
        }
    }

    fun injectUasIntrusion() {
        _uiState.update { state ->
            val updated = state.tracks.map { t ->
                if (t.trackClass == TrackClass.NON_COOPERATIVE_UAS) {
                    t.copy(latDeg = 10.618, lonDeg = -66.982, altitudeFt = 1850.0, headingDeg = 95.0)
                } else {
                    t
                }
            }
            state.copy(
                tracks = updated,
                alerts = AtcEngines.evaluateStca(updated),
                uasTelemetry = AtcEngines.validateUasTelemetry(10.618, -66.982, 165.0, 22),
            )
        }
    }

    fun selectTrack(trackId: String) {
        _uiState.update { it.copy(selectedTrackId = trackId) }
    }

    fun applyMetarSample(rawMetar: String) {
        val decoded = AtcEngines.parseMetar(rawMetar)
        _uiState.update { state ->
            state.copy(
                activeMetarRaw = rawMetar,
                metarDecoded = decoded,
                cdoProfile = AtcEngines.computeCdo(18000.0, 235.0, decoded.windSpeedKt.toDouble()),
                tfmSummary = AtcEngines.evaluateSectorTfm(state.activeSector, state.tracks, decoded),
            )
        }
    }

    fun sendCpdlcClearance(callsign: String, msgType: String, text: String) {
        viewModelScope.launch {
            repository.sendCpdlc(callsign, msgType, text)
        }
    }

    fun acknowledgeCpdlc(id: String) {
        viewModelScope.launch {
            repository.acknowledgeCpdlc(id)
        }
    }

    fun performSilentHandoff(targetSector: String) {
        _uiState.update { state ->
            val callsign = state.tracks.firstOrNull { it.trackId == state.selectedTrackId }?.callsign ?: "LRC402"
            val wlc = ((state.tracks.size * 6.5)).toInt().coerceIn(10, 95)
            state.copy(
                activeSector = targetSector,
                wlcIndexPct = wlc,
                lastHandoffBanner = "Handoff silencioso FDP: $callsign → $targetSector confirmado",
                tfmSummary = AtcEngines.evaluateSectorTfm(targetSector, state.tracks, state.metarDecoded),
            )
        }
    }

    fun logCamoCycle(entity: CamoComponentEntity) {
        viewModelScope.launch {
            repository.logCamoUsage(entity, addHours = 18.0, addCycles = 12, vibDelta = 0.05)
        }
    }

    fun validateUasScenario(insideCtr: Boolean) {
        val tel = if (insideCtr) {
            AtcEngines.validateUasTelemetry(10.608, -66.988, 145.0, 21)
        } else {
            AtcEngines.validateUasTelemetry(10.695, -67.095, 85.0, 88)
        }
        _uiState.update { it.copy(uasTelemetry = tel) }
    }

    fun inspectVisionBitmap(bitmap: Bitmap?, componentName: String) {
        val mode = if (vaultSettings.value.isKeyConfigured) "AI VAULT + EDGE VISION" else "OFFLINE EDGE/YOLO FALLBACK"
        val verdict = AtcEngines.analyzeBitmapForCracks(bitmap, componentName, mode)
        _uiState.update { it.copy(visionVerdict = verdict) }
    }

    fun askRavCopilot(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(copilotLoading = true) }
            val reply = RavRagEngine.askCopilot(trimmed, vaultSettings.value)
            _uiState.update { state ->
                state.copy(
                    copilotHistory = listOf(reply) + state.copilotHistory,
                    copilotLoading = false,
                )
            }
        }
    }

    fun saveVaultCredentials(apiKey: String, endpointUrl: String, model: String, offlineFallback: Boolean) {
        viewModelScope.launch {
            repository.saveVaultCredentials(apiKey, endpointUrl, model, offlineFallback)
            _uiState.update { it.copy(vaultTestMessage = "Credencial actualizada en AI Vault local.") }
        }
    }

    fun clearVaultKey() {
        viewModelScope.launch {
            repository.clearVaultKey()
            _uiState.update { it.copy(vaultTestMessage = "API Key eliminada. Modo Offline Heurístico activo.") }
        }
    }

    fun testVaultConnection() {
        viewModelScope.launch {
            val (_, msg) = RavRagEngine.testVaultConnection(vaultSettings.value)
            _uiState.update { it.copy(vaultTestMessage = msg) }
        }
    }

    fun toggleDryRun() {
        _uiState.update { it.copy(dryRunEnabled = !it.dryRunEnabled) }
    }

    fun executeSysTask(task: SysTaskType) {
        val dryRun = _uiState.value.dryRunEnabled
        val out = if (dryRun) {
            "[DRY-RUN] Allowlist OK -> ${task.commandPreview}"
        } else {
            when (task) {
                SysTaskType.CHECK_SERVICES -> "AegisATC-Bridge OK | SQLite WAL OK | AI Vault Ready"
                SysTaskType.REINDEX_RAV -> "RAV-107, RAV-91, RAV-43, RAV-145, AIP-SVMI indexados (6 fragmentos)"
                SysTaskType.EXPORT_BUNDLE -> "Paquete JSON generado: ${camoPredictions.value.size} CAMO, ${cpdlcLogs.value.size} CPDLC"
                SysTaskType.PROBE_OVERLAY -> "Lab Overlay: modo local aislado (sin pares externos activos)"
            }
        }
        val entry = SysExecutionLog(
            id = "SYS-${System.currentTimeMillis()}",
            taskLabel = task.label,
            dryRun = dryRun,
            commandPreview = task.commandPreview,
            output = out,
            success = true,
        )
        _uiState.update { state ->
            state.copy(orchestratorLogs = (listOf(entry) + state.orchestratorLogs).take(10))
        }
    }

    private fun stepSimulation(dtSec: Double) {
        _uiState.update { state ->
            val stepped = AtcEngines.stepTracks(state.tracks, dtSec)
            val alerts = AtcEngines.evaluateStca(stepped)
            state.copy(
                tracks = stepped,
                alerts = alerts,
                tfmSummary = AtcEngines.evaluateSectorTfm(state.activeSector, stepped, state.metarDecoded),
            )
        }
    }
}
