# AegisATC-Core (sincropilab / Cintrope)

Plataforma híbrida **Rust + Python** Local-First y consola móvil Android (**AegisATC**) para soporte operativo de aviación venezolana (FIR Maiquetía `SVMI` / `SVMC` / `SVVA` / `SVBC`) y operaciones UAS.

## Arquitectura del Workspace

- `crates/ai_vault`: Almacén único de API Key cifrado localmente (AES-256-GCM + `Zeroize`), redacción de secretos en `tracing`, API local `axum` y `IntelligenceProvider` con *fallback* automático offline/heurístico.
- `crates/camo_predictor`: Persistencia offline-first en SQLite (`rusqlite` modo WAL), cálculo de horas/ciclos TBO y predicción de fallas / RUL bajo RAV 43/145.
- `crates/rag_copilot`: Corpus normativo RAV/OACI (`RAV-107`, `RAV-91`, `RAV-43`, `RAV-145`, `AIP-VEN-SVMI`, `OACI-ANEXO-11`) con citas verificables y recuperación híbrida.
- `crates/uas_telemetry`: Telemetría MAVLink (`0.21+`, UDP/TCP, dialecto `ardupilotmega`), validación de geofencing CTR SVMI/SVMC y paquetes de visión RTSP/YOLO.
- `crates/atc_tracking`: Decodificador ADS-B (`opensky-network`, `adsbx_json` v2, `adsb_deku` + replay offline SVMI), `TrackFusionEngine`, **4D-TFM** (METAR/TAF, CDO, CTOT), **STCA+** (3 min con MVA El Ávila), **DCL/CPDLC** y **CWP-X**.
- `crates/sys_orchestrator`: Ejecutor de tareas locales con *allowlist* estricta, *dry-run* por defecto y *timeouts*.
- `crates/py_bridge` + `python/`: Extensión `PyO3` + `maturin` (`aegis_atc_bridge`) consumida por `python/rag_engine` y `python/vision_edge`.
- `app/`: Aplicación Android Jetpack Compose + Material 3 + Room SQLite offline-first para demostración en vivo.

## Verificación Local y en GitHub Actions

```bash
cargo fmt --all -- --check
cargo clippy --workspace --all-targets -- -D warnings
cargo test --workspace
pip install maturin
maturin develop --release
PYTHONPATH=python python -m unittest discover -s python/tests -v
```

## Guía de Demostración para Controlador Aéreo (FIR Maiquetía)

1. **Radar PPI y STCA+ (3 min)**: Observar tráficos cooperativos (`LRC402`, `VVC118`, `EST884`, `AMW205`) y dron no cooperativo (`UAS-DELT-01`) sobre el CTR de `SVMI` con anillo MVA del Macizo del Ávila (10,500 ft MSL). Al converger `LRC402` y `VVC118`, STCA+ calcula CPA y vector de escape hacia el sector norte (Mar Caribe).
2. **4D-TFM**: Decodificar METAR `SVMI`, revisar perfil de descenso continuo (CDO) y saturación de sector / CTOT.
3. **DCL/CPDLC y CWP-X**: Enviar autorización `ACL` o `LEVEL_CHANGE` sin voz VHF, registrar acuse `WILCO` y ejecutar *handoff* silencioso `SVMI_APP -> SVMI_ACC_EAST`.
4. **CAMO Predictivo y Visión UAS**: Registrar horas/ciclos offline en SQLite/Room, validar geofence RAV-107 y analizar grietas en fuselaje.
5. **AI Vault**: Registrar una única API Key (o probar en modo offline/heurístico sin clave).
