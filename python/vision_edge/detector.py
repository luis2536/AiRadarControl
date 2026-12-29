"""OpenCV/YOLO-compatible crack detection bridge with deterministic CI fallback."""

from __future__ import annotations

import json
from dataclasses import dataclass
import aegis_atc_bridge


@dataclass
class FrameMetrics:
    frame_id: str
    component: str
    mean_luma: float
    edge_density: float
    contrast_score: float


class CrackInspectionPipeline:
    def __init__(self, vault: aegis_atc_bridge.PyAiVault | None = None) -> None:
        self._vault = vault or aegis_atc_bridge.PyAiVault()

    def inspect_frame_metrics(self, metrics: FrameMetrics) -> dict[str, object]:
        verdict = json.loads(
            self._vault.vision_inspect_sync(
                metrics.frame_id,
                metrics.component,
                metrics.mean_luma,
                metrics.edge_density,
                metrics.contrast_score,
            )
        )
        return verdict
