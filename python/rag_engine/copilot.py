"""Unified RAV Copilot wrapper powered by Rust rag_copilot + ai_vault."""

from __future__ import annotations

import json
from dataclasses import dataclass
import aegis_atc_bridge


@dataclass
class CopilotReply:
    answer: str
    mode: str
    citations: list[dict[str, object]]


class RavCopilotClient:
    def __init__(self) -> None:
        self._vault = aegis_atc_bridge.PyAiVault()

    def register_api_key(self, api_key: str, endpoint_url: str | None = None) -> dict[str, object]:
        return json.loads(self._vault.register_key(api_key, endpoint_url, None))

    def ask(self, query: str, top_k: int = 3) -> CopilotReply:
        citations = json.loads(aegis_atc_bridge.rag_search_rav_json(query, top_k))
        context = "\n".join(
            f"[{c['doc_id']} | {c['section']}] {c['snippet']}" for c in citations
        )
        completion = json.loads(
            self._vault.complete_sync(
                "Eres Copiloto Normativo RAV/OACI para aviación venezolana.",
                f"Consulta: {query}\nFuentes:\n{context}",
            )
        )
        return CopilotReply(
            answer=completion["text"],
            mode=completion["mode"],
            citations=citations,
        )
