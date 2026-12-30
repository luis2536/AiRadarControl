use crate::provider::{
    AiCompletionRequest, AiCompletionResponse, IntelligenceProvider, ProviderMode, UnifiedAiRouter,
    VisionInspectionRequest, VisionInspectionResponse,
};
use crate::vault::{KeyVault, VaultStatus};
use axum::extract::State;
use axum::http::StatusCode;
use axum::routing::{get, post};

use axum::{Json, Router};

use serde::{Deserialize, Serialize};
use std::sync::Arc;

#[derive(Clone)]
pub struct VaultServerState {
    pub vault: Arc<KeyVault>,
    pub router: Arc<UnifiedAiRouter>,
}

#[derive(Debug, Deserialize)]
pub struct RegisterKeyPayload {
    pub api_key: String,
    pub endpoint_url: Option<String>,
    pub model: Option<String>,
}

#[derive(Debug, Serialize)]
pub struct TestConnectionResponse {
    pub reachable: bool,
    pub mode: ProviderMode,
    pub detail: String,
}

pub fn create_vault_router(vault: Arc<KeyVault>) -> Router {
    let router = Arc::new(UnifiedAiRouter::new(Arc::clone(&vault)));
    let state = VaultServerState { vault, router };
    Router::new()
        .route("/v1/vault/status", get(get_status))
        .route("/v1/vault/key", post(register_key))
        .route("/v1/vault/test", post(test_connection))
        .route("/v1/ai/complete", post(ai_complete))
        .route("/v1/ai/vision", post(ai_vision))
        .with_state(state)
}

async fn get_status(State(state): State<VaultServerState>) -> Json<VaultStatus> {
    Json(state.vault.status())
}

async fn register_key(
    State(state): State<VaultServerState>,
    Json(payload): Json<RegisterKeyPayload>,
) -> Result<Json<VaultStatus>, StatusCode> {
    state
        .vault
        .register_key(payload.api_key, payload.endpoint_url, payload.model)
        .map(Json)
        .map_err(|_| StatusCode::BAD_REQUEST)
}

async fn test_connection(State(state): State<VaultServerState>) -> Json<TestConnectionResponse> {
    let (reachable, mode, detail) = state.router.test_connection().await;
    Json(TestConnectionResponse {
        reachable,
        mode,
        detail,
    })
}

async fn ai_complete(
    State(state): State<VaultServerState>,
    Json(payload): Json<AiCompletionRequest>,
) -> Result<Json<AiCompletionResponse>, StatusCode> {
    state
        .router
        .complete(payload)
        .await
        .map(Json)
        .map_err(|_| StatusCode::BAD_GATEWAY)
}

async fn ai_vision(
    State(state): State<VaultServerState>,
    Json(payload): Json<VisionInspectionRequest>,
) -> Result<Json<VisionInspectionResponse>, StatusCode> {
    state
        .router
        .vision_inspect(payload)
        .await
        .map(Json)
        .map_err(|_| StatusCode::BAD_GATEWAY)
}
