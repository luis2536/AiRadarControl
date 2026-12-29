package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AirplanemodeActive
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.CpdlcLogEntity
import com.example.domain.AtcEngines
import com.example.domain.ConflictSeverity
import com.example.domain.RadarTrack
import com.example.domain.StcaConflictAlert
import com.example.domain.TrackClass
import com.example.ui.AtcScreenState
import com.example.ui.theme.AmberUas
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CyanTelemetry
import com.example.ui.theme.EmeraldNominal
import com.example.ui.theme.JetBrainsMonoFont
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun RadarAtcScreen(
    state: AtcScreenState,
    cpdlcLogs: List<CpdlcLogEntity>,
    onToggleSim: () -> Unit,
    onResetSim: () -> Unit,
    onInjectIntrusion: () -> Unit,
    onSelectTrack: (String) -> Unit,
    onApplyMetar: (String) -> Unit,
    onSendCpdlc: (String, String, String) -> Unit,
    onAckCpdlc: (String) -> Unit,
    onSilentHandoff: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        item {
            RadarScopeCard(
                state = state,
                onToggleSim = onToggleSim,
                onResetSim = onResetSim,
                onInjectIntrusion = onInjectIntrusion,
                onSelectTrack = onSelectTrack,
            )
        }

        if (state.alerts.isNotEmpty()) {
            item {
                Text(
                    text = "STCA+ CONFLICTOS TÁCTICOS (${state.alerts.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = CrimsonAlert,
                )
            }
            items(state.alerts, key = { "${it.trackA}-${it.trackB}" }) { alert ->
                StcaAlertCard(alert = alert)
            }
        }

        item {
            TfmMetarCard(state = state, onApplyMetar = onApplyMetar)
        }

        item {
            CpdlcAndCwpCard(
                state = state,
                cpdlcLogs = cpdlcLogs,
                onSendCpdlc = onSendCpdlc,
                onAckCpdlc = onAckCpdlc,
                onSilentHandoff = onSilentHandoff,
            )
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun RadarScopeCard(
    state: AtcScreenState,
    onToggleSim: () -> Unit,
    onResetSim: () -> Unit,
    onInjectIntrusion: () -> Unit,
    onSelectTrack: (String) -> Unit,
) {
    val textMeasurer = rememberTextMeasurer()
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Radar, contentDescription = "Radar FIR Maiquetía", tint = CyanTelemetry)
                    Column {
                        Text("PPI FIR Maiquetía (SVMI)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "20 NM Range • MVA Sur 10,500 ft (El Ávila)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Surface(
                    color = if (state.alerts.any { it.severity == ConflictSeverity.CRITICAL_STCA }) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.tertiaryContainer
                    },
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(
                        text = if (state.alerts.isEmpty()) "CLEAR" else "STCA ${state.alerts.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (state.alerts.any { it.severity == ConflictSeverity.CRITICAL_STCA }) {
                            CrimsonAlert
                        } else {
                            EmeraldNominal
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.15f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF040A12))
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp)),
            ) {
                RadarPpiCanvas(
                    tracks = state.tracks,
                    alerts = state.alerts,
                    selectedTrackId = state.selectedTrackId,
                    textMeasurer = textMeasurer,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.tracks.forEach { track ->
                    val selected = track.trackId == state.selectedTrackId
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectTrack(track.trackId) },
                        label = {
                            Text(
                                "${track.callsign} FL${(track.altitudeFt / 100.0).roundToInt().toString().padStart(3, '0')}",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (track.trackClass == TrackClass.NON_COOPERATIVE_UAS) AmberUas else CyanTelemetry,
                                    ),
                            )
                        },
                        modifier = Modifier.testTag("track_chip_${track.trackId}"),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onToggleSim,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sim_toggle_button"),
                ) {
                    Icon(
                        if (state.simulationRunning) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (state.simulationRunning) "Pausar" else "Reanudar")
                }
                OutlinedButton(
                    onClick = onInjectIntrusion,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AmberUas),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("inject_uas_button"),
                ) {
                    Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Intrusión UAS")
                }
                OutlinedButton(
                    onClick = onResetSim,
                    modifier = Modifier.testTag("reset_sim_button"),
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Reiniciar escenario", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun RadarPpiCanvas(
    tracks: List<RadarTrack>,
    alerts: List<StcaConflictAlert>,
    selectedTrackId: String?,
    textMeasurer: TextMeasurer,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val maxRadius = (size.minDimension / 2f) * 0.88f
        val rangeNm = 20.0f

        // South Terrain / El Ávila MVA hazard shading
        drawArc(
            color = CrimsonAlert.copy(alpha = 0.12f),
            startAngle = 20f,
            sweepAngle = 140f,
            useCenter = true,
            topLeft = Offset(cx - maxRadius, cy - maxRadius),
            size = androidx.compose.ui.geometry.Size(maxRadius * 2, maxRadius * 2),
        )

        // Concentric range rings (5 NM CTR, 10 NM, 15 NM, 20 NM)
        listOf(0.25f, 0.50f, 0.75f, 1.0f).forEachIndexed { idx, frac ->
            val r = maxRadius * frac
            drawCircle(
                color = if (idx == 0) AmberUas.copy(alpha = 0.55f) else Color(0xFF1D3B56),
                radius = r,
                center = Offset(cx, cy),
                style = Stroke(
                    width = if (idx == 0) 2f else 1.2f,
                    pathEffect = if (idx == 0) PathEffect.dashPathEffect(floatArrayOf(8f, 6f)) else null,
                ),
            )
        }

        // Crosshairs
        drawLine(Color(0xFF173147), Offset(cx - maxRadius, cy), Offset(cx + maxRadius, cy), 1f)
        drawLine(Color(0xFF173147), Offset(cx, cy - maxRadius), Offset(cx, cy + maxRadius), 1f)

        // SVMI Center Marker
        drawCircle(CyanTelemetry, radius = 4.5f, center = Offset(cx, cy))

        fun toCanvas(lat: Double, lon: Double): Offset {
            val dyNm = (lat - AtcEngines.SVMI_LAT) * 60.0
            val dxNm = (lon - AtcEngines.SVMI_LON) * 60.0 * cos(AtcEngines.SVMI_LAT * PI / 180.0)
            val pxPerNm = maxRadius / rangeNm
            return Offset(
                x = (cx + dxNm * pxPerNm).toFloat(),
                y = (cy - dyNm * pxPerNm).toFloat(),
            )
        }

        // Conflict lines
        alerts.forEach { alert ->
            val a = tracks.firstOrNull { it.callsign == alert.trackA }
            val b = tracks.firstOrNull { it.callsign == alert.trackB }
            if (a != null && b != null) {
                drawLine(
                    color = CrimsonAlert,
                    start = toCanvas(a.latDeg, a.lonDeg),
                    end = toCanvas(b.latDeg, b.lonDeg),
                    strokeWidth = 2.5f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f)),
                )
            }
        }

        // Tracks + velocity vectors + data blocks
        tracks.forEach { t ->
            val pos = toCanvas(t.latDeg, t.lonDeg)
            val color = when {
                t.trackClass == TrackClass.NON_COOPERATIVE_UAS -> AmberUas
                t.trackId == selectedTrackId -> Color.White
                else -> CyanTelemetry
            }
            val hdgRad = t.headingDeg * PI / 180.0
            val vecLen = (t.groundSpeedKt / 14.0).coerceIn(14.0, 38.0).toFloat()
            val tip = Offset(
                pos.x + (vecLen * sin(hdgRad)).toFloat(),
                pos.y - (vecLen * cos(hdgRad)).toFloat(),
            )
            drawLine(color, pos, tip, strokeWidth = 2f)
            if (t.trackClass == TrackClass.NON_COOPERATIVE_UAS) {
                drawCircle(color, radius = 7f, center = pos, style = Stroke(width = 2.2f))
            } else {
                drawCircle(color, radius = 5.5f, center = pos)
            }
            if (t.trackId == selectedTrackId) {
                drawCircle(CyanTelemetry.copy(alpha = 0.35f), radius = 13f, center = pos, style = Stroke(width = 2f))
            }

            val label = "${t.callsign}\n${(t.altitudeFt / 100.0).roundToInt().toString().padStart(3, '0')} ${t.groundSpeedKt.roundToInt()}KT"
            val measured = textMeasurer.measure(
                text = label,
                style = TextStyle(
                    fontFamily = JetBrainsMonoFont,
                    fontSize = 9.sp,
                    color = color,
                ),
            )
            val labelX = (pos.x + 10f).coerceIn(4f, size.width - measured.size.width - 4f)
            val labelY = (pos.y - 12f).coerceIn(4f, size.height - measured.size.height - 4f)
            drawText(measured, topLeft = Offset(labelX, labelY))
        }
    }
}

@Composable
private fun StcaAlertCard(alert: StcaConflictAlert) {
    val accent = if (alert.severity == ConflictSeverity.CRITICAL_STCA) CrimsonAlert else AmberUas
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.border(1.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(14.dp)),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${alert.trackA} ↔ ${alert.trackB}",
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                )
                Text(
                    "CPA ${alert.timeToCpaSec}s • ${alert.minSepNm} NM / ${alert.verticalSepFt} ft",
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                )
            }
            Text(
                text = alert.rationale,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }
}

@Composable
private fun TfmMetarCard(state: AtcScreenState, onApplyMetar: (String) -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("4D-TFM • METAR/TAF y Descenso CDO", style = MaterialTheme.typography.titleMedium)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AssistChip(
                    onClick = { onApplyMetar("METAR SVMI 291830Z 09014KT 6000 FEW020 SCT080 Q1012 28/22") },
                    label = { Text("SVMI VFR") },
                    modifier = Modifier.testTag("metar_svmi_vfr"),
                )
                AssistChip(
                    onClick = { onApplyMetar("METAR SVMI 291900Z 11022KT 3200 TSRA BKN012 Q1009 25/24") },
                    label = { Text("SVMI TSRA IFR") },
                    modifier = Modifier.testTag("metar_svmi_ifr"),
                )
                AssistChip(
                    onClick = { onApplyMetar("METAR SVMC 291830Z 05016KT 9999 FEW025 Q1011 33/24") },
                    label = { Text("SVMC Maracaibo") },
                    modifier = Modifier.testTag("metar_svmc"),
                )
            }
            Text(
                state.activeMetarRaw,
                style = MaterialTheme.typography.labelSmall,
                color = CyanTelemetry,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "Viento ${state.metarDecoded.windDirDeg}°/${state.metarDecoded.windSpeedKt}KT • QNH ${state.metarDecoded.qnhHpa}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    if (state.metarDecoded.isIfr) "IFR" else "VMC",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (state.metarDecoded.isIfr) AmberUas else EmeraldNominal,
                )
            }
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(10.dp),
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "Sector ${state.tfmSummary.sectorName}: ${state.tfmSummary.saturationPct}% (CTOT +${state.tfmSummary.ctotDelayMin} min)",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (state.tfmSummary.rerouteRecommended) AmberUas else EmeraldNominal,
                    )
                    Text(state.tfmSummary.advisoryText, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Perfil CDO: " + state.cdoProfile.joinToString(" → ") { "${it.distToTouchdownNm}NM/${it.altitudeFt}ft" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun CpdlcAndCwpCard(
    state: AtcScreenState,
    cpdlcLogs: List<CpdlcLogEntity>,
    onSendCpdlc: (String, String, String) -> Unit,
    onAckCpdlc: (String) -> Unit,
    onSilentHandoff: (String) -> Unit,
) {
    val activeTrack = state.tracks.firstOrNull { it.trackId == state.selectedTrackId } ?: state.tracks.first()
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
                Text("DCL/CPDLC & CWP-X", style = MaterialTheme.typography.titleMedium)
                Text(
                    "WLC ${state.wlcIndexPct}% • ${state.activeSector}",
                    style = MaterialTheme.typography.labelMedium,
                    color = CyanTelemetry,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        onSendCpdlc(
                            activeTrack.callsign,
                            "LEVEL_CHANGE",
                            "CLIMB TO FL140 REPORT LEVEL",
                        )
                    },
                    modifier = Modifier.testTag("cpdlc_send_level"),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("CPDLC FL140 (${activeTrack.callsign})")
                }
                OutlinedButton(
                    onClick = { onSilentHandoff("SVMI_ACC_E") },
                    modifier = Modifier.testTag("cwp_handoff_button"),
                ) {
                    Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Handoff → ACC_E")
                }
            }

            AnimatedVisibility(visible = state.lastHandoffBanner != null) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        state.lastHandoffBanner.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        color = EmeraldNominal,
                        modifier = Modifier.padding(8.dp),
                    )
                }
            }

            cpdlcLogs.take(4).forEach { entry ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { if (!entry.acknowledged) onAckCpdlc(entry.id) }
                        .testTag("cpdlc_row_${entry.callsign}"),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${entry.callsign} • ${entry.messageType}",
                                style = MaterialTheme.typography.labelMedium,
                                color = CyanTelemetry,
                            )
                            Text(entry.clearanceText, style = MaterialTheme.typography.bodySmall)
                        }
                        if (entry.acknowledged) {
                            Icon(
                                Icons.Default.CheckCircle,
                                contentDescription = "WILCO",
                                tint = EmeraldNominal,
                                modifier = Modifier.size(20.dp),
                            )
                        } else {
                            Text("TAP WILCO", style = MaterialTheme.typography.labelSmall, color = AmberUas)
                        }
                    }
                }
            }
        }
    }
}
