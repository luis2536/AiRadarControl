package com.example.domain

enum class TrackClass {
    COOPERATIVE_ADSB,
    NON_COOPERATIVE_UAS,
    EMERGENCY_SQUAWK,
}

data class RadarTrack(
    val trackId: String,
    val callsign: String,
    val trackClass: TrackClass,
    val latDeg: Double,
    val lonDeg: Double,
    val altitudeFt: Double,
    val groundSpeedKt: Double,
    val headingDeg: Double,
    val verticalRateFpm: Double,
    val squawk: String,
    val sector: String,
)

enum class ConflictSeverity {
    MONITOR,
    CAUTION,
    CRITICAL_STCA,
}

data class StcaConflictAlert(
    val trackA: String,
    val trackB: String,
    val severity: ConflictSeverity,
    val timeToCpaSec: Int,
    val minSepNm: Double,
    val verticalSepFt: Int,
    val escapeTarget: String,
    val suggestedHeadingDeg: Int,
    val suggestedAltitudeFt: Int,
    val mvaFloorFt: Int,
    val rationale: String,
)

data class MetarDecoded(
    val station: String,
    val raw: String,
    val windDirDeg: Int,
    val windSpeedKt: Int,
    val visibilityM: Int,
    val qnhHpa: Int,
    val tempC: Int,
    val dewpointC: Int,
    val isIfr: Boolean,
)

data class CdoPoint(
    val distToTouchdownNm: Double,
    val altitudeFt: Int,
    val iasKt: Int,
)

data class SectorTfmSummary(
    val sectorName: String,
    val saturationPct: Int,
    val ctotDelayMin: Int,
    val rerouteRecommended: Boolean,
    val advisoryText: String,
)

enum class CamoSeverity {
    NOMINAL,
    ADVISORY,
    CRITICAL,
    GROUNDED,
}

data class CamoPrediction(
    val componentId: String,
    val aircraftReg: String,
    val partName: String,
    val ataChapter: String,
    val hoursAccumulated: Double,
    val tboHoursLimit: Double,
    val cyclesAccumulated: Int,
    val tboCyclesLimit: Int,
    val vibrationRms: Double,
    val egtMarginC: Double,
    val remainingHours: Double,
    val remainingCycles: Int,
    val failureProb50h: Double,
    val severity: CamoSeverity,
    val actionNote: String,
)

data class UasTelemetryState(
    val uasId: String,
    val latDeg: Double,
    val lonDeg: Double,
    val altAglM: Double,
    val batteryPct: Int,
    val linkProtocol: String,
    val geofenceApproved: Boolean,
    val violations: List<String>,
)

data class VisionInspectionVerdict(
    val frameId: String,
    val component: String,
    val defectDetected: Boolean,
    val severity: String,
    val confidence: Double,
    val edgeDensity: Double,
    val summary: String,
    val modeLabel: String,
)

data class RavCitation(
    val docId: String,
    val section: String,
    val page: Int,
    val snippet: String,
    val score: Double,
)

data class CopilotExchange(
    val id: String,
    val query: String,
    val answer: String,
    val citations: List<RavCitation>,
    val modeLabel: String,
)

enum class SysTaskType(val label: String, val commandPreview: String) {
    CHECK_SERVICES("Verificar servicios locales", "python3 -c \"import aegis_atc_bridge; print('OK')\""),
    REINDEX_RAV("Re-indexar corpus RAV", "python3 -m rag_engine.indexer --check"),
    EXPORT_BUNDLE("Exportar paquete telemetría", "aegis-ctl export --camo --cpdlc --stca"),
    PROBE_OVERLAY("Sondear red laboratorio (Tailscale)", "tailscale status --json"),
}

data class SysExecutionLog(
    val id: String,
    val taskLabel: String,
    val dryRun: Boolean,
    val commandPreview: String,
    val output: String,
    val success: Boolean,
)
