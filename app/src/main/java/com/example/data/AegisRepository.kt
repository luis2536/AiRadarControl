package com.example.data

import com.example.data.local.AegisDao
import com.example.data.local.CamoComponentEntity
import com.example.data.local.CpdlcLogEntity
import com.example.data.local.VaultPreferences
import com.example.data.local.VaultSettings
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class AegisRepository(
    private val dao: AegisDao,
    private val vaultPrefs: VaultPreferences,
) {
    val camoComponents: Flow<List<CamoComponentEntity>> = dao.observeCamoComponents()
    val cpdlcLogs: Flow<List<CpdlcLogEntity>> = dao.observeCpdlcLogs()
    val vaultSettings: Flow<VaultSettings> = vaultPrefs.settingsFlow

    suspend fun ensureSeeded() {
        val now = System.currentTimeMillis()
        if (dao.countCamoComponents() == 0) {
            dao.upsertCamoComponents(
                listOf(
                    CamoComponentEntity(
                        componentId = "YV3041-PT6A-HOT",
                        aircraftReg = "YV-3041",
                        partName = "Sección Caliente PT6A-67D",
                        ataChapter = "ATA-72",
                        hoursAccumulated = 3440.0,
                        tboHoursLimit = 3600.0,
                        cyclesAccumulated = 2910,
                        tboCyclesLimit = 3000,
                        vibrationRms = 0.44,
                        egtMarginC = 11.0,
                        updatedAtEpochMs = now,
                    ),
                    CamoComponentEntity(
                        componentId = "YV2890-MLG-ACT",
                        aircraftReg = "YV-2890",
                        partName = "Actuador Tren Principal LH",
                        ataChapter = "ATA-32",
                        hoursAccumulated = 1850.0,
                        tboHoursLimit = 4000.0,
                        cyclesAccumulated = 1410,
                        tboCyclesLimit = 3500,
                        vibrationRms = 0.14,
                        egtMarginC = 35.0,
                        updatedAtEpochMs = now,
                    ),
                    CamoComponentEntity(
                        componentId = "UAS-M300-ROTOR",
                        aircraftReg = "UAS-INSP-01",
                        partName = "Propulsión Brushless / ESC",
                        ataChapter = "UAS-PROP",
                        hoursAccumulated = 468.0,
                        tboHoursLimit = 500.0,
                        cyclesAccumulated = 935,
                        tboCyclesLimit = 1000,
                        vibrationRms = 0.62,
                        egtMarginC = 22.0,
                        updatedAtEpochMs = now,
                    ),
                ),
            )
        }
        if (dao.countCpdlcLogs() == 0) {
            dao.insertCpdlcLog(
                CpdlcLogEntity(
                    id = UUID.randomUUID().toString(),
                    callsign = "LRC402",
                    messageType = "ACL",
                    clearanceText = "CLEARED CDO VIA SVMI VOR RWY 10 QNH 1012",
                    acknowledged = true,
                    timestampEpochMs = now - 90_000L,
                ),
            )
            dao.insertCpdlcLog(
                CpdlcLogEntity(
                    id = UUID.randomUUID().toString(),
                    callsign = "EST884",
                    messageType = "LEVEL_CHANGE",
                    clearanceText = "DESCEND TO FL120 REPORT PASSING FL140",
                    acknowledged = false,
                    timestampEpochMs = now - 30_000L,
                ),
            )
        }
    }

    suspend fun logCamoUsage(item: CamoComponentEntity, addHours: Double, addCycles: Int, vibDelta: Double) {
        dao.upsertCamoComponent(
            item.copy(
                hoursAccumulated = item.hoursAccumulated + addHours,
                cyclesAccumulated = item.cyclesAccumulated + addCycles,
                vibrationRms = ((item.vibrationRms + vibDelta).coerceIn(0.05, 1.2) * 100).toInt() / 100.0,
                updatedAtEpochMs = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun sendCpdlc(callsign: String, msgType: String, text: String) {
        dao.insertCpdlcLog(
            CpdlcLogEntity(
                id = UUID.randomUUID().toString(),
                callsign = callsign,
                messageType = msgType,
                clearanceText = text,
                acknowledged = false,
                timestampEpochMs = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun acknowledgeCpdlc(id: String) = dao.acknowledgeCpdlcLog(id)

    suspend fun saveVaultCredentials(
        apiKey: String,
        endpointUrl: String,
        model: String,
        offlineFallback: Boolean,
    ) = vaultPrefs.saveCredentials(apiKey, endpointUrl, model, offlineFallback)

    suspend fun clearVaultKey() = vaultPrefs.clearKey()
}
