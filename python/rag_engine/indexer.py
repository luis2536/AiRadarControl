"""CLI check and local RAV regulation re-indexer."""

from __future__ import annotations

import argparse
import json
import aegis_atc_bridge


def check_index(query: str = "SVMI UAS 400 ft") -> dict[str, object]:
    citations = json.loads(aegis_atc_bridge.rag_search_rav_json(query, 3))
    return {"status": "ok", "citations_found": len(citations), "sample": citations}


def main() -> None:
    parser = argparse.ArgumentParser(description="AegisATC RAV RAG Indexer")
    parser.add_argument("--check", action="store_true", help="Verify Rust RAG index")
    args = parser.parse_args()
    if args.check:
        print(json.dumps(check_index(), ensure_ascii=False))


if __name__ == "__main__":
    main()
