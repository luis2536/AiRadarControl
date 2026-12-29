package com.example

import com.example.data.local.CamoComponentEntity
import com.example.domain.AtcEngines
import com.example.domain.CamoSeverity
import com.example.domain.ConflictSeverity
import com.example.domain.RavRagEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AtcEnginesTest {
    @Test
    fun stcaDetectsConflictInMaiquetiaReplay() {
        val tracks = AtcEngines.initialMaiquetiaTracks()
        val alerts = AtcEngines.evaluateStca(tracks, 180.0)
        assertTrue(alerts.isNotEmpty())
        assertEquals(ConflictSeverity.CRITICAL_STCA, alerts.first().severity)
    }

    @Test
    fun uasCtrValidationRejectsSvmiIntrusion() {
        val insideCtr = AtcEngines.validateUasTelemetry(10.605, -66.990, 140.0, 20)
        assertFalse(insideCtr.geofenceApproved)
        assertTrue(insideCtr.violations.size >= 3)

        val outsideCtr = AtcEngines.validateUasTelemetry(10.710, -67.120, 90.0, 85)
        assertTrue(outsideCtr.geofenceApproved)
    }

    @Test
    fun camoPredictorFlagsGroundedWhenTboExceeded() {
        val entity = CamoComponentEntity(
            componentId = "TEST-PT6A",
            aircraftReg = "YV-3041",
            partName = "Hot Section",
            ataChapter = "ATA-72",
            hoursAccumulated = 3620.0,
            tboHoursLimit = 3600.0,
            cyclesAccumulated = 3010,
            tboCyclesLimit = 3000,
            vibrationRms = 0.72,
            egtMarginC = 8.0,
            updatedAtEpochMs = 0L,
        )
        val pred = AtcEngines.predictCamo(entity)
        assertEquals(CamoSeverity.GROUNDED, pred.severity)
        assertEquals(0, pred.remainingCycles)
    }

    @Test
    fun ravRagReturnsVerifiableCitations() {
        val hits = RavRagEngine.retrieve("Límites UAS RAV 107 cerca de SVMI", 3)
        assertTrue(hits.isNotEmpty())
        assertEquals("RAV-107", hits.first().docId)
    }
}
