import json
import unittest

import aegis_atc_bridge
from rag_engine.copilot import RavCopilotClient
from vision_edge.detector import CrackInspectionPipeline, FrameMetrics


class BridgeIntegrationTest(unittest.TestCase):
    def test_tracks_and_stca_pipeline(self) -> None:
        tracks_json = aegis_atc_bridge.replay_maiquetia_tracks_json()
        tracks = json.loads(tracks_json)
        self.assertGreaterEqual(len(tracks), 4)

        alerts = json.loads(aegis_atc_bridge.evaluate_stca_json(tracks_json, 180.0))
        self.assertTrue(len(alerts) >= 1)
        self.assertIn("escape_maneuver", alerts[0])

    def test_metar_and_uas_geofence(self) -> None:
        metar = json.loads(
            aegis_atc_bridge.parse_metar_json("METAR SVMI 291800Z 09014KT 9999 FEW020 Q1014 29/22")
        )
        self.assertEqual(metar["station"], "SVMI")

        wps = json.dumps([{"seq": 1, "lat_deg": 10.6015, "lon_deg": -66.99, "alt_agl_m": 40.0}])
        report = json.loads(aegis_atc_bridge.validate_uas_mission_json(wps, 90))
        self.assertFalse(report["approved"])

    def test_camo_rag_and_vision(self) -> None:
        camo = aegis_atc_bridge.PyCamoStore()
        preds = json.loads(camo.evaluate_all_json())
        self.assertGreaterEqual(len(preds), 3)

        copilot = RavCopilotClient()
        reply = copilot.ask("Límite de altitud RAV 107 cerca de SVMI")
        self.assertTrue(len(reply.citations) >= 1)

        vision = CrackInspectionPipeline()
        verdict = vision.inspect_frame_metrics(
            FrameMetrics(
                frame_id="FRM-001",
                component="Wing Spar LH",
                mean_luma=0.52,
                edge_density=0.78,
                contrast_score=0.69,
            )
        )
        self.assertTrue(verdict["defect_detected"])


if __name__ == "__main__":
    unittest.main()
