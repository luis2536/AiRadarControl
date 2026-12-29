package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.CamoComponentEntity
import com.example.domain.CamoPrediction
import com.example.domain.CamoSeverity
import com.example.domain.UasTelemetryState
import com.example.domain.VisionInspectionVerdict
import com.example.ui.theme.AmberUas
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CyanTelemetry
import com.example.ui.theme.EmeraldNominal

@Composable
fun CamoUasScreen(
    camoEntities: List<CamoComponentEntity>,
    camoPredictions: List<CamoPrediction>,
    uasTelemetry: UasTelemetryState,
    visionVerdict: VisionInspectionVerdict,
    onLogCamoCycle: (CamoComponentEntity) -> Unit,
    onValidateUas: (Boolean) -> Unit,
    onInspectVision: (Bitmap?, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            val bmp = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, _, _ ->
                        decoder.isMutableRequired = true
                    }
                } else {
                    @Suppress("DEPRECATION")
                    MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
                }
            } catch (_: Exception) {
                null
            }
            onInspectVision(bmp, "Fuselaje / Ala Foto Seleccionada")
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        item {
            Text(
                "CAMO PREDICTIVO OFFLINE-FIRST (SQLITE WAL / ROOM)",
                style = MaterialTheme.typography.titleSmall,
                color = CyanTelemetry,
            )
        }

        items(camoPredictions, key = { it.componentId }) { pred ->
            val entity = camoEntities.firstOrNull { it.componentId == pred.componentId }
            CamoCard(
                pred = pred,
                onLogCycle = { if (entity != null) onLogCamoCycle(entity) },
            )
        }

        item {
            UasGeofenceCard(
                uas = uasTelemetry,
                onValidateUas = onValidateUas,
            )
        }

        item {
            VisionInspectionCard(
                verdict = visionVerdict,
                onPickPhoto = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                onRunSimulatedFrame = { onInspectVision(null, "Fuselaje Remache B-04") },
            )
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun CamoCard(
    pred: CamoPrediction,
    onLogCycle: () -> Unit,
) {
    val badgeColor = when (pred.severity) {
        CamoSeverity.NOMINAL -> EmeraldNominal
        CamoSeverity.ADVISORY -> CyanTelemetry
        CamoSeverity.CRITICAL -> AmberUas
        CamoSeverity.GROUNDED -> CrimsonAlert
    }
    val progress = (pred.hoursAccumulated / pred.tboHoursLimit).toFloat().coerceIn(0f, 1f)

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Build, contentDescription = null, tint = badgeColor, modifier = Modifier.size(18.dp))
                    Column {
                        Text("${pred.aircraftReg} • ${pred.partName}", style = MaterialTheme.typography.titleSmall)
                        Text(pred.ataChapter, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Surface(color = badgeColor.copy(alpha = 0.18f), shape = RoundedCornerShape(8.dp)) {
                    Text(
                        pred.severity.name,
                        style = MaterialTheme.typography.labelMedium,
                        color = badgeColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            LinearProgressIndicator(
                progress = { progress },
                color = badgeColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "RUL: ${pred.remainingHours}h / ${pred.remainingCycles} cyc",
                    style = MaterialTheme.typography.labelMedium,
                )
                Text(
                    "P(falla 50h): ${(pred.failureProb50h * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = badgeColor,
                )
            }
            Text(pred.actionNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            OutlinedButton(
                onClick = onLogCycle,
                modifier = Modifier.testTag("camo_log_${pred.componentId}"),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Registrar +18h / +12 Ciclos")
            }
        }
    }
}

@Composable
private fun UasGeofenceCard(
    uas: UasTelemetryState,
    onValidateUas: (Boolean) -> Unit,
) {
    val accent = if (uas.geofenceApproved) EmeraldNominal else CrimsonAlert
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.FlightTakeoff, contentDescription = null, tint = AmberUas)
                    Text("Telemetría UAS & Geofencing RAV-107", style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    if (uas.geofenceApproved) "APROBADO" else "RECHAZADO",
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                )
            }
            Text(
                "${uas.uasId} • ${uas.linkProtocol} • AGL ${uas.altAglM.toInt()}m • BAT ${uas.batteryPct}%",
                style = MaterialTheme.typography.labelSmall,
                color = CyanTelemetry,
            )
            uas.violations.forEach { v ->
                Text("• $v", style = MaterialTheme.typography.bodySmall, color = CrimsonAlert)
            }
            if (uas.violations.isEmpty()) {
                Text("• Ruta libre fuera de CTR SVMI/SVMC y <= 120m AGL.", style = MaterialTheme.typography.bodySmall, color = EmeraldNominal)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onValidateUas(false) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("uas_safe_route"),
                ) {
                    Text("Ruta Segura")
                }
                Button(
                    onClick = { onValidateUas(true) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("uas_ctr_violation"),
                ) {
                    Text("Probar CTR SVMI")
                }
            }
        }
    }
}

@Composable
private fun VisionInspectionCard(
    verdict: VisionInspectionVerdict,
    onPickPhoto: () -> Unit,
    onRunSimulatedFrame: () -> Unit,
) {
    val accent = if (verdict.defectDetected) AmberUas else EmeraldNominal
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Visión Edge: Grietas en Fuselaje", style = MaterialTheme.typography.titleMedium)
                Text(verdict.severity, style = MaterialTheme.typography.labelMedium, color = accent)
            }
            Text(
                "${verdict.frameId} • ${verdict.component} • Conf ${(verdict.confidence * 100).toInt()}% (${verdict.modeLabel})",
                style = MaterialTheme.typography.labelSmall,
                color = CyanTelemetry,
            )
            Text(verdict.summary, style = MaterialTheme.typography.bodySmall)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onPickPhoto,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("vision_pick_photo"),
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Analizar Foto")
                }
                OutlinedButton(
                    onClick = onRunSimulatedFrame,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("vision_sample_frame"),
                ) {
                    Text("Frame Fuselaje")
                }
            }
        }
    }
}
