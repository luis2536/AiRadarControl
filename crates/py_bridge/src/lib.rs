use ai_vault::{
    AiCompletionRequest, IntelligenceProvider, KeyVault, UnifiedAiRouter, VaultConfig,
    VisionInspectionRequest,
};
use atc_tracking::{FusedTrack, TrackFusionEngine};
use camo_predictor::CamoStore;
use pyo3::exceptions::PyValueError;
use pyo3::prelude::*;
use rag_copilot::RavKnowledgeBase;
use std::sync::{Arc, Mutex};
use tokio::runtime::Runtime;
use uas_telemetry::Waypoint;

use atc_tracking::{
    decode_mode_s_hex, evaluate_stca_conflicts, parse_adsbx_v2_json, parse_metar,
    parse_opensky_json, replay_maiquetia_tracks,
};
use camo_predictor::seed_venezuelan_fleet;
use uas_telemetry::{default_venezuela_geofences, validate_mission};

fn to_py_err(err: impl std::fmt::Display) -> PyErr {
    PyValueError::new_err(err.to_string())
}

#[pyfunction]
fn replay_maiquetia_tracks_json() -> PyResult<String> {
    let mut fusion = TrackFusionEngine::default();
    fusion.ingest_adsb(&replay_maiquetia_tracks());
    serde_json::to_string(&fusion.snapshot()).map_err(to_py_err)
}

#[pyfunction]
fn parse_opensky_to_json(payload: &str) -> PyResult<String> {
    let obs = parse_opensky_json(payload).map_err(to_py_err)?;
    serde_json::to_string(&obs).map_err(to_py_err)
}

#[pyfunction]
fn parse_adsbx_to_json(payload: &str) -> PyResult<String> {
    let obs = parse_adsbx_v2_json(payload).map_err(to_py_err)?;
    serde_json::to_string(&obs).map_err(to_py_err)
}

#[pyfunction]
fn decode_mode_s_to_json(raw_hex: &str) -> PyResult<String> {
    let decoded = decode_mode_s_hex(raw_hex).map_err(to_py_err)?;
    serde_json::to_string(&decoded).map_err(to_py_err)
}

#[pyfunction]
fn evaluate_stca_json(tracks_json: &str, lookahead_sec: f64) -> PyResult<String> {
    let tracks: Vec<FusedTrack> = serde_json::from_str(tracks_json).map_err(to_py_err)?;
    let alerts = evaluate_stca_conflicts(&tracks, lookahead_sec);
    serde_json::to_string(&alerts).map_err(to_py_err)
}

#[pyfunction]
fn parse_metar_json(raw_metar: &str) -> PyResult<String> {
    let report = parse_metar(raw_metar);
    serde_json::to_string(&report).map_err(to_py_err)
}

#[pyfunction]
fn validate_uas_mission_json(waypoints_json: &str, battery_pct: u8) -> PyResult<String> {
    let waypoints: Vec<Waypoint> = serde_json::from_str(waypoints_json).map_err(to_py_err)?;
    let fences = default_venezuela_geofences();
    let report = validate_mission(&waypoints, battery_pct, &fences);
    serde_json::to_string(&report).map_err(to_py_err)
}

#[pyfunction]
fn rag_search_rav_json(query: &str, top_k: usize) -> PyResult<String> {
    let kb = RavKnowledgeBase::default();
    let citations = kb.retrieve(query, top_k);
    serde_json::to_string(&citations).map_err(to_py_err)
}

#[pyclass]
pub struct PyAiVault {
    vault: Arc<KeyVault>,
    router: UnifiedAiRouter,
    runtime: Runtime,
}

#[pymethods]
impl PyAiVault {
    #[new]
    fn new() -> PyResult<Self> {
        let vault = Arc::new(KeyVault::in_memory(VaultConfig::default()));
        let router = UnifiedAiRouter::new(Arc::clone(&vault));
        let runtime = Runtime::new().map_err(to_py_err)?;
        Ok(Self {
            vault,
            router,
            runtime,
        })
    }

    #[pyo3(signature = (api_key, endpoint_url=None, model=None))]
    fn register_key(
        &self,
        api_key: &str,
        endpoint_url: Option<String>,
        model: Option<String>,
    ) -> PyResult<String> {
        let status = self
            .vault
            .register_key(api_key, endpoint_url, model)
            .map_err(to_py_err)?;
        serde_json::to_string(&status).map_err(to_py_err)
    }

    fn status_json(&self) -> PyResult<String> {
        serde_json::to_string(&self.vault.status()).map_err(to_py_err)
    }

    fn complete_sync(&self, system_prompt: &str, user_prompt: &str) -> PyResult<String> {
        let req = AiCompletionRequest {
            system_prompt: system_prompt.to_string(),
            user_prompt: user_prompt.to_string(),
            max_tokens: 256,
        };
        let res = self
            .runtime
            .block_on(self.router.complete(req))
            .map_err(to_py_err)?;
        serde_json::to_string(&res).map_err(to_py_err)
    }

    fn vision_inspect_sync(
        &self,
        frame_id: &str,
        component: &str,
        mean_luma: f32,
        edge_density: f32,
        contrast_score: f32,
    ) -> PyResult<String> {
        let req = VisionInspectionRequest {
            frame_id: frame_id.to_string(),
            component: component.to_string(),
            mean_luma,
            edge_density,
            contrast_score,
        };
        let res = self
            .runtime
            .block_on(self.router.vision_inspect(req))
            .map_err(to_py_err)?;
        serde_json::to_string(&res).map_err(to_py_err)
    }
}

#[pyclass]
pub struct PyCamoStore {
    store: Mutex<CamoStore>,
}

#[pymethods]
impl PyCamoStore {
    #[new]
    fn new() -> PyResult<Self> {
        let store = CamoStore::in_memory().map_err(to_py_err)?;
        seed_venezuelan_fleet(&store).map_err(to_py_err)?;
        Ok(Self {
            store: Mutex::new(store),
        })
    }

    fn log_usage(
        &self,
        component_id: &str,
        delta_hours: f64,
        delta_cycles: u32,
        vibration_rms: f64,
        egt_margin_c: f64,
    ) -> PyResult<String> {
        let guard = self
            .store
            .lock()
            .map_err(|_| PyValueError::new_err("camo mutex poisoned"))?;
        let updated = guard
            .log_flight_usage(
                component_id,
                delta_hours,
                delta_cycles,
                vibration_rms,
                egt_margin_c,
            )
            .map_err(to_py_err)?;
        serde_json::to_string(&updated).map_err(to_py_err)
    }

    fn evaluate_all_json(&self) -> PyResult<String> {
        let guard = self
            .store
            .lock()
            .map_err(|_| PyValueError::new_err("camo mutex poisoned"))?;
        let preds = guard.evaluate_all().map_err(to_py_err)?;
        serde_json::to_string(&preds).map_err(to_py_err)
    }
}

#[pymodule]
fn aegis_atc_bridge(m: &Bound<'_, PyModule>) -> PyResult<()> {
    m.add_function(wrap_pyfunction!(replay_maiquetia_tracks_json, m)?)?;
    m.add_function(wrap_pyfunction!(parse_opensky_to_json, m)?)?;
    m.add_function(wrap_pyfunction!(parse_adsbx_to_json, m)?)?;
    m.add_function(wrap_pyfunction!(decode_mode_s_to_json, m)?)?;
    m.add_function(wrap_pyfunction!(evaluate_stca_json, m)?)?;
    m.add_function(wrap_pyfunction!(parse_metar_json, m)?)?;
    m.add_function(wrap_pyfunction!(validate_uas_mission_json, m)?)?;
    m.add_function(wrap_pyfunction!(rag_search_rav_json, m)?)?;
    m.add_class::<PyAiVault>()?;
    m.add_class::<PyCamoStore>()?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn bridge_helpers_return_valid_json() {
        let tracks_json = replay_maiquetia_tracks_json().expect("tracks");
        let stca_json = evaluate_stca_json(&tracks_json, 180.0).expect("stca");
        assert!(stca_json.contains("escape_maneuver"));
    }
}
