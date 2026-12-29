package com.example.domain

import android.graphics.Bitmap
import com.example.data.local.CamoComponentEntity
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object AtcEngines {
    const val SVMI_LAT = 10.6012
    const val SVMI_LON = -66.9912

    fun initialMaiquetiaTracks(): List<RadarTrack> = listOf(
        RadarTrack(
            trackId = "0D811A",
            callsign = "LRC402",
            trackClass = TrackClass.COOPERATIVE_ADSB,
            latDeg = 10.642,
            lonDeg = -67.080,
            altitudeFt = 8500.0,
            groundSpeedKt = 260.0,
            headingDeg = 102.0,
            verticalRateFpm = -150.0,
            squawk = "4211",
            sector = "SVMI_APP",
        ),
        RadarTrack(
            trackId = "0D824F",
            callsign = "VVC118",
            trackClass = TrackClass.COOPERATIVE_ADSB,
            latDeg = 10.618,
            lonDeg = -66.890,
            altitudeFt = 8200.0,
            groundSpeedKt = 245.0,
            headingDeg = 280.0,
            verticalRateFpm = 150.0,
            squawk = "4235",
            sector = "SVMI_APP",
        ),
        RadarTrack(
            trackId = "0D8401",
            callsign = "EST884",
            trackClass = TrackClass.COOPERATIVE_ADSB,
            latDeg = 10.745,
            lonDeg = -66.960,
            altitudeFt = 14500.0,
            groundSpeedKt = 340.0,
            headingDeg = 172.0,
            verticalRateFpm = -1400.0,
            squawk = "5102",
            sector = "SVMI_ACC_E",
        ),
        RadarTrack(
            trackId = "0D89B2",
            callsign = "AMW205",
            trackClass = TrackClass.COOPERATIVE_ADSB,
            latDeg = 10.480,
            lonDeg = -67.210,
            altitudeFt = 19000.0,
            groundSpeedKt = 390.0,
            headingDeg = 72.0,
            verticalRateFpm = 0.0,
            squawk = "5120",
            sector = "SVMI_ACC_W",
        ),
        RadarTrack(
            trackId = "UAS-DELT-01",
            callsign = "UAS-DELT-01",
            trackClass = TrackClass.NON_COOPERATIVE_UAS,
            latDeg = 10.625,
            lonDeg = -67.015,
            altitudeFt = 380.0,
            groundSpeedKt = 24.0,
            headingDeg = 48.0,
            verticalRateFpm = 0.0,
            squawk = "N/A",
            sector = "SVMI_CTR",
        ),
    )

    fun stepTracks(tracks: List<RadarTrack>, dtSec: Double): List<RadarTrack> {
        return tracks.map { t ->
            val (nextLat, nextLon, nextAlt) = projectTrack(t, dtSec)
            val distFromSvmi = haversineNm(nextLat, nextLon, SVMI_LAT, SVMI_LON)
            val boundedHeading = if (distFromSvmi > 24.0) (t.headingDeg + 180.0) % 360.0 else t.headingDeg
            val boundedAlt = nextAlt.coerceIn(if (t.trackClass == TrackClass.NON_COOPERATIVE_UAS) 120.0 else 2500.0, 28000.0)
            t.copy(
                latDeg = nextLat,
                lonDeg = nextLon,
                altitudeFt = boundedAlt,
                headingDeg = boundedHeading,
            )
        }
    }

    fun evaluateStca(tracks: List<RadarTrack>, lookaheadSec: Double = 180.0): List<StcaConflictAlert> {
        val alerts = mutableListOf<StcaConflictAlert>()
        for (i in tracks.indices) {
            for (j in i + 1 until tracks.size) {
                val a = tracks[i]
                val b = tracks[j]
                var bestT = 0.0
                var minNm = Double.MAX_VALUE
                var minVft = Double.MAX_VALUE
                val steps = (lookaheadSec / 10.0).toInt()
                for (s in 0..steps) {
                    val t = min(s * 10.0, lookaheadSec)
                    val (la, loa, aa) = projectTrack(a, t)
                    val (lb, lob, ab) = projectTrack(b, t)
                    val d = haversineNm(la, loa, lb, lob)
                    val v = abs(aa - ab)
                    if (d < minNm) {
                        minNm = d
                        minVft = v
                        bestT = t
                    }
                }
                val isUas = a.trackClass == TrackClass.NON_COOPERATIVE_UAS ||
                    b.trackClass == TrackClass.NON_COOPERATIVE_UAS
                val lateralThreshold = if (isUas) 2.5 else 5.0
                if (minNm <= lateralThreshold && minVft <= 1000.0) {
                    val severity = when {
                        minNm <= 1.5 || (minNm <= 3.0 && minVft <= 500.0) -> ConflictSeverity.CRITICAL_STCA
                        minNm <= 3.5 -> ConflictSeverity.CAUTION
                        else -> ConflictSeverity.MONITOR
                    }
                    val primary = if (a.trackClass != TrackClass.NON_COOPERATIVE_UAS) a else b
                    val southOfSvmi = primary.latDeg < 10.60
                    val mvaFloor = if (southOfSvmi) 10500 else 2500
                    val escapeHdg = if (southOfSvmi) 20 else ((primary.headingDeg.roundToInt() + 35) % 360)
                    val escapeAlt = max(primary.altitudeFt.roundToInt() + 1000, mvaFloor)
                    alerts += StcaConflictAlert(
                        trackA = a.callsign,
                        trackB = b.callsign,
                        severity = severity,
                        timeToCpaSec = bestT.roundToInt(),
                        minSepNm = (minNm * 100.0).roundToInt() / 100.0,
                        verticalSepFt = minVft.roundToInt(),
                        escapeTarget = primary.callsign,
                        suggestedHeadingDeg = escapeHdg,
                        suggestedAltitudeFt = escapeAlt,
                        mvaFloorFt = mvaFloor,
                        rationale = "Vectorizar ${primary.callsign} rumbo ${escapeHdg.toString().padStart(3, '0')}° / $escapeAlt ft (MVA sector: $mvaFloor ft MSL).",
                    )
                }
            }
        }
        return alerts.sortedBy { it.minSepNm }
    }

    fun parseMetar(raw: String): MetarDecoded {
        val tokens = raw.trim().split(Regex("\\s+"))
        val station = tokens.firstOrNull { it.length == 4 && it.all { c -> c.isUpperCase() } } ?: "SVMI"
        var windDir = 90
        var windSpd = 12
        var vis = 9999
        var qnh = 1013
        var temp = 28
        var dew = 22
        tokens.forEach { tok ->
            when {
                tok.endsWith("KT") && tok.length >= 7 -> {
                    windDir = tok.substring(0, 3).toIntOrNull() ?: windDir
                    windSpd = tok.substring(3, 5).toIntOrNull() ?: windSpd
                }
                tok.length == 4 && tok.all { it.isDigit() } -> {
                    vis = tok.toIntOrNull() ?: vis
                }
                tok.startsWith("Q") && tok.length == 5 -> {
                    qnh = tok.drop(1).toIntOrNull() ?: qnh
                }
                tok.contains("/") && tok.length <= 7 -> {
                    val parts = tok.split("/")
                    if (parts.size == 2) {
                        temp = parts[0].replace('M', '-').toIntOrNull() ?: temp
                        dew = parts[1].replace('M', '-').toIntOrNull() ?: dew
                    }
                }
            }
        }
        val ifr = vis < 5000 || raw.contains("TSRA") || raw.contains("OVC00")
        return MetarDecoded(station, raw.trim(), windDir, windSpd, vis, qnh, temp, dew, ifr)
    }

    fun computeCdo(cruiseAltFt: Double = 18000.0, fieldElevFt: Double = 235.0, headwindKt: Double = 12.0): List<CdoPoint> {
        val altLoss = max(1000.0, cruiseAltFt - fieldElevFt)
        val todNm = (altLoss / 318.0) * (1.0 - (headwindKt / 400.0).coerceIn(-0.12, 0.12))
        return (0..4).map { i ->
            val frac = i / 4.0
            val dist = todNm * (1.0 - frac)
            val alt = (fieldElevFt + altLoss * (1.0 - frac)).roundToInt()
            val ias = when {
                alt > 10000 -> 280
                dist > 10.0 -> 240
                else -> 185
            }
            CdoPoint(((dist * 10.0).roundToInt() / 10.0), alt, ias)
        }
    }

    fun evaluateSectorTfm(sectorName: String, tracks: List<RadarTrack>, metar: MetarDecoded): SectorTfmSummary {
        val capacity = 6.0
        val wxFactor = if (metar.isIfr) 1.25 else 1.0
        val sat = (((tracks.size * wxFactor) / capacity) * 100.0).coerceIn(0.0, 100.0).roundToInt()
        val reroute = sat >= 80
        val delay = when {
            sat >= 90 -> 15
            reroute -> 8
            else -> 0
        }
        val text = if (reroute) {
            "Saturación $sat% en $sectorName (QNH ${metar.qnhHpa} hPa). Activar Rerouting UG431 y CTOT +$delay min."
        } else {
            "Flujo TFM nominal ($sat% ocupación) en $sectorName. Perfil CDO activo."
        }
        return SectorTfmSummary(sectorName, sat, delay, reroute, text)
    }

    fun predictCamo(entity: CamoComponentEntity): CamoPrediction {
        val remHours = max(0.0, entity.tboHoursLimit - entity.hoursAccumulated)
        val remCycles = max(0, entity.tboCyclesLimit - entity.cyclesAccumulated)
        val hourRatio = if (entity.tboHoursLimit > 0) entity.hoursAccumulated / entity.tboHoursLimit else 1.0
        val cycleRatio = if (entity.tboCyclesLimit > 0) entity.cyclesAccumulated.toDouble() / entity.tboCyclesLimit else 1.0
        val wear = max(hourRatio, cycleRatio)
        val vibPenalty = (entity.vibrationRms / 0.85).coerceIn(0.0, 1.5)
        val egtPenalty = if (entity.egtMarginC < 15.0) ((15.0 - entity.egtMarginC) / 15.0).coerceIn(0.0, 1.0) else 0.0
        val hazard = (wear.pow(2.6) * 0.65 + vibPenalty * 0.25 + egtPenalty * 0.20).coerceIn(0.0, 1.0)
        val adjRemHours = max(0.0, remHours * (1.0 - vibPenalty * 0.18))

        val (severity, action) = when {
            remHours <= 0.0 || remCycles == 0 || hazard >= 0.88 -> CamoSeverity.GROUNDED to
                "AOG inmediato (${entity.ataChapter}): Límite TBO/sensor excedido. Ejecutar Overhaul RAV 145."
            hazard >= 0.68 || adjRemHours < 40.0 || remCycles < 25 -> CamoSeverity.CRITICAL to
                "Inspección NDT en <15h (${adjRemHours.roundToInt()}h rem). Vibración ${entity.vibrationRms} ips."
            hazard >= 0.45 || wear >= 0.78 -> CamoSeverity.ADVISORY to
                "Planificar orden CAMO en próximo Check A (${adjRemHours.roundToInt()}h / $remCycles ciclos)."
            else -> CamoSeverity.NOMINAL to "Parámetros dentro de envolvente nominal RAV 43."
        }
        return CamoPrediction(
            componentId = entity.componentId,
            aircraftReg = entity.aircraftReg,
            partName = entity.partName,
            ataChapter = entity.ataChapter,
            hoursAccumulated = entity.hoursAccumulated,
            tboHoursLimit = entity.tboHoursLimit,
            cyclesAccumulated = entity.cyclesAccumulated,
            tboCyclesLimit = entity.tboCyclesLimit,
            vibrationRms = entity.vibrationRms,
            egtMarginC = entity.egtMarginC,
            remainingHours = (adjRemHours * 10.0).roundToInt() / 10.0,
            remainingCycles = remCycles,
            failureProb50h = (hazard * 1000.0).roundToInt() / 1000.0,
            severity = severity,
            actionNote = action,
        )
    }

    fun validateUasTelemetry(latDeg: Double, lonDeg: Double, altAglM: Double, batteryPct: Int): UasTelemetryState {
        val violations = mutableListOf<String>()
        val distSvmi = haversineNm(latDeg, lonDeg, SVMI_LAT, SVMI_LON)
        if (distSvmi <= 5.0) {
            violations += "Invasión CTR SVMI 5 NM (dist=${((distSvmi * 100).roundToInt() / 100.0)} NM) sin autorización INAC."
        }
        if (altAglM > 120.0) {
            violations += "Altitud ${altAglM.roundToInt()}m excede techo RAV 107 (120m / 400 ft AGL)."
        }
        if (batteryPct < 25) {
            violations += "Batería $batteryPct% por debajo del umbral fail-safe RTH (25%)."
        }
        return UasTelemetryState(
            uasId = "UAS-DELT-01",
            latDeg = latDeg,
            lonDeg = lonDeg,
            altAglM = altAglM,
            batteryPct = batteryPct,
            linkProtocol = "MAVLink v2 / ArduPilotMega",
            geofenceApproved = violations.isEmpty(),
            violations = violations,
        )
    }

    fun analyzeBitmapForCracks(bitmap: Bitmap?, componentName: String, modeLabel: String): VisionInspectionVerdict {
        if (bitmap == null) {
            val score = 0.74
            return VisionInspectionVerdict(
                frameId = "SIM-FUSELAGE-04",
                component = componentName,
                defectDetected = true,
                severity = "MODERATE",
                confidence = score,
                edgeDensity = 0.71,
                summary = "Patrón de microfisura longitudinal detectado en junta remachada ($componentName). Se recomienda verificación NDT por TMA RAV 145.",
                modeLabel = modeLabel,
            )
        }
        val scaled = Bitmap.createScaledBitmap(bitmap, 96, 96, true)
        var gradientAccum = 0.0
        var count = 0
        for (y in 1 until scaled.height - 1) {
            for (x in 1 until scaled.width - 1) {
                val c = luma(scaled.getPixel(x, y))
                val r = luma(scaled.getPixel(x + 1, y))
                val d = luma(scaled.getPixel(x, y + 1))
                val g = abs(c - r) + abs(c - d)
                if (g > 0.14) gradientAccum += 1.0
                count++
            }
        }
        val edgeDensity = if (count > 0) (gradientAccum / count).coerceIn(0.0, 1.0) else 0.0
        val confidence = (0.35 + edgeDensity * 1.4).coerceIn(0.15, 0.97)
        val detected = edgeDensity >= 0.16
        val severity = when {
            edgeDensity >= 0.30 -> "CRITICAL"
            detected -> "MODERATE"
            else -> "NOMINAL"
        }
        val summary = if (detected) {
            "Densidad de bordes estructurales ${(edgeDensity * 100).roundToInt()}% en $componentName: posible discontinuidad superficial. Validar con ensayo NDT (RAV 145)."
        } else {
            "Superficie continua en $componentName (densidad de bordes ${(edgeDensity * 100).roundToInt()}%). Sin indicios de grieta."
        }
        return VisionInspectionVerdict(
            frameId = "IMG-${System.currentTimeMillis() % 10000}",
            component = componentName,
            defectDetected = detected,
            severity = severity,
            confidence = (confidence * 100).roundToInt() / 100.0,
            edgeDensity = (edgeDensity * 100).roundToInt() / 100.0,
            summary = summary,
            modeLabel = modeLabel,
        )
    }

    private fun luma(argb: Int): Double {
        val r = ((argb shr 16) and 0xFF) / 255.0
        val g = ((argb shr 8) and 0xFF) / 255.0
        val b = (argb and 0xFF) / 255.0
        return 0.299 * r + 0.587 * g + 0.114 * b
    }

    private fun projectTrack(track: RadarTrack, dtSec: Double): Triple<Double, Double, Double> {
        val distNm = track.groundSpeedKt * (dtSec / 3600.0)
        val hdgRad = track.headingDeg * (PI / 180.0)
        val dLat = (distNm * cos(hdgRad)) / 60.0
        val cosLat = max(0.2, abs(cos(track.latDeg * (PI / 180.0))))
        val dLon = (distNm * sin(hdgRad)) / (60.0 * cosLat)
        val dAlt = track.verticalRateFpm * (dtSec / 60.0)
        return Triple(track.latDeg + dLat, track.lonDeg + dLon, track.altitudeFt + dAlt)
    }

    fun haversineNm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val rNm = 3440.065
        val dLat = (lat2 - lat1) * (PI / 180.0)
        val dLon = (lon2 - lon1) * (PI / 180.0)
        val a = sin(dLat / 2).pow(2) +
            cos(lat1 * (PI / 180.0)) * cos(lat2 * (PI / 180.0)) * sin(dLon / 2).pow(2)
        return 2.0 * rNm * atan2(sqrt(a), sqrt(max(0.0, 1.0 - a)))
    }
}
